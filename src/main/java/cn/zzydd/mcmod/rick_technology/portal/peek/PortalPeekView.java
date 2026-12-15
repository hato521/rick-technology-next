package cn.zzydd.mcmod.rick_technology.portal.peek;

import cn.zzydd.mcmod.rick_technology.Diagnostics;
import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import cn.zzydd.mcmod.rick_technology.entity.PortalPeekHead;
import cn.zzydd.mcmod.rick_technology.network.PortalVisualPacket;
import cn.zzydd.mcmod.rick_technology.portal.PortalEntity;
import cn.zzydd.mcmod.rick_technology.portal.PortalFootprint;
import cn.zzydd.mcmod.rick_technology.portal.PortalPeek;
import cn.zzydd.mcmod.rick_technology.snapshot.SnapshotServer;
import com.mojang.datafixers.util.Pair;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.*;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.util.AbortableIterationConsumer.Continuation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** A separate read-only viewport with its own chunk ticket and entity audience. */
@Mod.EventBusSubscriber(modid = RickPortalTechnology.MOD_ID)
public final class PortalPeekView {
    public static final int RADIUS = 2;
    private static final int CHUNKS = (2 * RADIUS + 1) * (2 * RADIUS + 1);
    private static final int MAX_ENTITIES = 256;
    private static final int CHUNK_BUDGET = 8;
    private static final int PREPARE_TIMEOUT = 220;
    private static final int NATIVE_OFFER_TIMEOUT = 24;
    private static final int NATIVE_MAX_CHUNKS = 2;
    private static final TicketType<UUID> VIEW = TicketType.create("rick_portal_peek", Comparator.<UUID>naturalOrder());
    private static final Map<UUID, Stream> STREAMS = new LinkedHashMap<>();
    private static final Map<UUID, Presentation> PRESENTATIONS = new HashMap<>();
    private static final Map<ServerLevel, Map<ChunkHolder, LevelChunk>> VIEW_CHANGES = new IdentityHashMap<>();

    private PortalPeekView() {}

    public static void initialize() {
        PeekViewPackets.register();
        PortalPeek.addListener(new PortalPeek.Listener() {
            @Override public void updated(PortalPeek.Session session) { reconcile(session); }
            @Override public void ended(PortalPeek.Session session) { remove(session); }
        });
    }

    private record Presentation(UUID session, ServerPlayer viewer, PortalEntity source, PortalEntity target,
                                PortalVisualPacket.Pressure entry, PortalVisualPacket.Pressure exit, float stroke, int headId) {
        static Presentation of(PortalPeek.Session s) {
            // The entry keeps the original body's impact pixel. At the exit, the liquid follows
            // the back of the head, which is higher than the body's contact on an upright portal.
            return new Presentation(s.id(), s.player(), s.source(), s.target(),
                    pressure(s.source(), s.contact(), s.entrySide().reverse()),
                    pressure(s.target(), s.surfacePoint(), s.exitNormal()), (float)s.exitStroke(),
                    cn.zzydd.mcmod.rick_technology.entity.PortalPeekHeads.entityId(s.id()));
        }
        PeekViewPackets.Body body(boolean hidden) {
            return new PeekViewPackets.Body(session, viewer.getUUID(), hidden);
        }
        PeekViewPackets.Spring entry(boolean held) {
            return new PeekViewPackets.Spring(session, source.getUUID(), entry, held, false, stroke, -1, source.getId());
        }
        PeekViewPackets.Spring exit(boolean held) {
            return new PeekViewPackets.Spring(session, target.getUUID(), exit, held, true, stroke, headId, target.getId());
        }
    }

    private static PortalVisualPacket.Pressure pressure(PortalEntity face, Vec3 point, Vec3 motion) {
        Vec3 normal = Vec3.atLowerCornerOf(face.normal().getNormal());
        Vec3 right = face.normal().getAxis() == Direction.Axis.Y ? new Vec3(1, 0, 0)
                : new Vec3(normal.z, 0, -normal.x);
        Vec3 offset = point.subtract(face.position());
        float x = (float)(offset.dot(right) / PortalFootprint.QUAD_RADIUS);
        float y = (float)(offset.dot(normal.cross(right)) / PortalFootprint.QUAD_RADIUS);
        return new PortalVisualPacket.Pressure(x, y, motion.dot(normal) >= 0 ? 1 : -1);
    }

    private record EntityPose(Vec3 location, float yaw, float pitch, float headYaw, boolean onGround) {
        static EntityPose of(Entity entity) {
            return new EntityPose(entity.position(), entity.getYRot(), entity.getXRot(), entity.getYHeadRot(), entity.onGround());
        }
    }

    private static final class Stream {
        private final UUID id;
        private final ServerPlayer viewer;
        private final ServerLevel level;
        private final ChunkPos center;
        private final AABB bounds;
        private final List<ChunkPos> pending;
        private final Set<Long> sent = new HashSet<>();
        private final Map<Integer, Entity> entities = new HashMap<>();
        private final Map<Integer, EntityPose> poses = new HashMap<>();
        private final UUID target;
        private final PortalEntity entrance;
        private int began;
        private boolean nativeView;
        private PeekViewPackets.Frame frame;

        private Stream(PortalPeek.Session session) {
            id = session.id();
            viewer = session.player();
            entrance = session.source();
            level = (ServerLevel)session.target().level();
            target = session.target().getUUID();
            center = session.target().chunkPosition();
            bounds = new AABB((center.x - RADIUS) * 16, level.getMinBuildHeight(), (center.z - RADIUS) * 16,
                    (center.x + RADIUS + 1) * 16, level.getMaxBuildHeight(), (center.z + RADIUS + 1) * 16);
            pending = candidates(center);
        }

        void open(PortalPeek.Session session) {
            frame = PeekViewPackets.Frame.of(session);
            int range = Math.min(NATIVE_MAX_CHUNKS, Math.max(0, level.getServer().getPlayerList().getViewDistance() - 2));
            ChunkPos observer = viewer.chunkPosition();
            nativeView = viewer.level() == level && range > 0
                    && Math.max(Math.abs(center.x - observer.x), Math.abs(center.z - observer.z)) <= range;
            begin();
        }

        void begin() {
            began = level.getServer().getTickCount();
            // The outer ring is FULL for drawing. The live endpoint already holds
            // an ordinary portal ticket at this same centre for vanilla simulation.
            if (!nativeView) level.getChunkSource().addRegionTicket(VIEW, center, RADIUS, id);
            var type = level.registryAccess().registryOrThrow(Registries.DIMENSION_TYPE)
                    .getResourceKey(level.dimensionType()).orElseThrow().location();
            send(new PeekViewPackets.Begin(id, level.dimension().location(), type, target,
                    BiomeManager.obfuscateSeed(level.getSeed()), level.isDebug(), level.isFlat(),
                    center.x, center.z, RADIUS, nativeView, frame));
            if (!nativeView) {
                // Begin establishes the session first. A normal CANCEL can then suppress the
                // speculative photo before any terrain is sent, including after a native miss.
                SnapshotServer.preparePeek(viewer, entrance, id);
                sync();
            }
            Diagnostics.debug("PORTAL_PEEK_VIEW_REQUEST {} dimension={} chunk={} native={}", id, level.dimension().location(), center, nativeView);
        }

        void usePrivateView() {
            nativeView = false;
            begin();
        }

        void send(Object packet) {
            if (viewer.connection != null) PeekViewPackets.send(viewer, packet);
        }

        void sync() {
            long day = level.getDayTime();
            if (!level.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_DAYLIGHT)) day = -Math.max(day, 1L);
            send(new PeekViewPackets.Sync(id, level.getGameTime(), day, level.getRainLevel(1), level.getThunderLevel(1)));
        }

        void close() {
            if (!nativeView) level.getChunkSource().removeRegionTicket(VIEW, center, RADIUS, id);
            send(new PeekViewPackets.End(id));
            entities.values().forEach(entity -> clearTracking(viewer, entity));
            Diagnostics.debug("PORTAL_PEEK_VIEW_RELEASE {} chunks={}", id, sent.size());
        }

        int provide(int budget) {
            var iterator = pending.iterator();
            while (budget > 0 && iterator.hasNext()) {
                ChunkPos next = iterator.next();
                var chunk = level.getChunkSource().getChunkNow(next.x, next.z);
                if (chunk == null || !chunk.isLightCorrect()) continue;
                if (!packet(new ClientboundLevelChunkWithLightPacket(chunk, level.getLightEngine(), null, null))) {
                    Diagnostics.warn("PORTAL_PEEK_VIEW_CHUNK_UNAVAILABLE {} chunk={}", id, next);
                    PortalPeek.viewFailed(viewer, id);
                    return budget - 1;
                }
                sent.add(next.toLong());
                iterator.remove();
                --budget;
            }
            return budget;
        }

        boolean packet(Packet<?> packet) {
            return viewer.connection != null && PeekViewPackets.forward(viewer, id, packet);
        }

        void entities() {
            if (sent.isEmpty()) return;
            List<Entity> current = new ArrayList<>();
            // The actual body may be inside this same level's streamed terrain. The normal
            // player pairing packet creates a RemotePlayer only in the detached ClientLevel.
            // Keep the real entity ID and pose so equipment, motion and culling work as usual.
            if (frame.ready() && viewer.level() == level && bounds.intersects(viewer.getBoundingBox())
                    && sent.contains(viewer.chunkPosition().toLong())) current.add(viewer);
            level.getEntities().get(EntityTypeTest.forClass(Entity.class), bounds, entity -> {
                // Vanilla markers are server-only. Exclude them before they consume a view slot or request a spawn packet.
                if (entity != viewer && !(entity instanceof Marker) && !entity.isRemoved()
                        && sent.contains(entity.chunkPosition().toLong())) {
                    current.add(entity);
                }
                return current.size() >= MAX_ENTITIES * 4 ? Continuation.ABORT : Continuation.CONTINUE;
            });
            current.sort(Comparator.<Entity>comparingInt(entity -> entity == viewer ? -1
                            : entity instanceof PortalEntity || entity instanceof PortalPeekHead ? 0 : 1)
                    .thenComparingDouble(entity -> entity.distanceToSqr(frame.eye())).thenComparingInt(Entity::getId));
            Map<Integer, Entity> previous = new HashMap<>(entities);
            int count = Math.min(MAX_ENTITIES, current.size());
            for (int i = 0; i < count; i++) {
                Entity entity = current.get(i);
                int id = entity.getId();
                EntityPose pose = EntityPose.of(entity);
                if (previous.remove(id) == null) {
                    if (pairing(entity)) poses.put(id, pose);
                } else {
                    EntityPose old = poses.put(id, pose);
                    if (pose.equals(old)) continue;
                    // Keep this audience independent of the native tracker's relative position origin.
                    packet(new ClientboundTeleportEntityPacket(entity));
                    if (entity instanceof LivingEntity && (old == null || pose.headYaw != old.headYaw)) {
                        packet(new ClientboundRotateHeadPacket(entity, (byte)(pose.headYaw * 256 / 360)));
                    }
                }
            }
            if (!previous.isEmpty()) {
                for (int id : previous.keySet()) {
                    entities.remove(id);
                    poses.remove(id);
                    clearTracking(viewer, previous.get(id));
                }
                packet(new ClientboundRemoveEntitiesPacket(previous.keySet().stream().mapToInt(Integer::intValue).toArray()));
            }
        }

        private boolean pairing(Entity entity) {
            if (entity instanceof ServerPlayer player && player.connection == null) return false;
            Packet<?> spawn = entity.getAddEntityPacket();
            if (!(spawn instanceof ClientboundAddEntityPacket || spawn instanceof ClientboundAddPlayerPacket
                    || spawn instanceof ClientboundAddExperienceOrbPacket
                    || spawn instanceof ClientboundCustomPayloadPacket custom && PeekViewPackets.isForgeSpawn(custom))) return false;
            entities.put(entity.getId(), entity);
            packet(spawn);
            var data = entity.getEntityData().getNonDefaultValues();
            if (data != null && !data.isEmpty()) packet(new ClientboundSetEntityDataPacket(entity.getId(), data));
            if (entity instanceof LivingEntity living) {
                var attributes = living.getAttributes().getSyncableAttributes();
                if (!attributes.isEmpty()) packet(new ClientboundUpdateAttributesPacket(entity.getId(), attributes));
                var equipment = new ArrayList<Pair<EquipmentSlot, ItemStack>>();
                for (var slot : EquipmentSlot.values()) {
                    ItemStack stack = living.getItemBySlot(slot);
                    if (!stack.isEmpty()) equipment.add(Pair.of(slot, stack.copy()));
                }
                if (!equipment.isEmpty()) packet(new ClientboundSetEquipmentPacket(entity.getId(), equipment));
                packet(new ClientboundRotateHeadPacket(entity, (byte)(living.getYHeadRot() * 256 / 360)));
            }
            publishTracking(viewer, entity);
            return true;
        }
    }

    private static List<ChunkPos> candidates(ChunkPos center) {
        var order = new ArrayList<ChunkPos>();
        for (int x = -RADIUS; x <= RADIUS; x++) {
            for (int z = -RADIUS; z <= RADIUS; z++) order.add(new ChunkPos(center.x + x, center.z + z));
        }
        order.sort(Comparator.comparingInt(p -> (p.x - center.x) * (p.x - center.x) + (p.z - center.z) * (p.z - center.z)));
        return order;
    }

    private static void reconcile(PortalPeek.Session session) {
        UUID player = session.player().getUUID();
        Stream stream = STREAMS.get(player);
        if (stream == null) {
            stream = new Stream(session);
            STREAMS.put(player, stream);
            stream.open(session);
        } else if (!stream.id.equals(session.id())) {
            return;
        }
        PeekViewPackets.Frame frame = PeekViewPackets.Frame.of(session);
        if (!stream.frame.equals(frame)) {
            stream.frame = frame;
            stream.send(frame);
        }
        if (!session.viewReady()) return;
        var after = Presentation.of(session);
        var before = PRESENTATIONS.put(player, after);
        if (before == null) {
            nativeAndRemote(after.viewer, after.body(true));
            stream.entities();
        }
        boolean strokeChanged = before == null || before.stroke != after.stroke;
        if (strokeChanged || !before.entry.equals(after.entry)) nativeAndRemote(after.source, after.entry(true));
        if (strokeChanged || !before.exit.equals(after.exit)) nativeAndRemote(after.target, after.exit(true));
    }

    private static void remove(PortalPeek.Session session) {
        UUID player = session.player().getUUID();
        var stream = STREAMS.get(player);
        if (stream != null && stream.id.equals(session.id())) {
            STREAMS.remove(player);
            stream.close();
        }
        var presentation = PRESENTATIONS.remove(player);
        if (presentation != null && presentation.session.equals(session.id())) {
            nativeAndRemote(presentation.viewer, presentation.body(false));
            nativeAndRemote(presentation.source, presentation.entry(false));
            nativeAndRemote(presentation.target, presentation.exit(false));
        }
    }

    private static void nativeAndRemote(Entity entity, Object state) {
        PeekViewPackets.trackers(entity, state);
        for (Stream stream : STREAMS.values()) {
            if (entity.level() == stream.level && stream.entities.get(entity.getId()) == entity) stream.send(state);
        }
    }

    static void ready(ServerPlayer player, UUID session, boolean nativeView) {
        var stream = STREAMS.get(player.getUUID());
        if (stream == null || stream.viewer != player || !stream.id.equals(session) || stream.nativeView != nativeView
                || (stream.nativeView ? player.level() != stream.level : stream.sent.size() != CHUNKS)) return;
        var before=PortalPeek.session(player);
        PortalPeek.ready(player, session);
        // A stream being open is not proof of a visible exit. Only the first validated
        // ready transition of the same detached session can authorize its photo.
        if (!nativeView && before!=null && !before.viewReady()) {
            var now=PortalPeek.session(player);
            if(now!=null && now.viewReady() && session.equals(now.id()))
                SnapshotServer.peeked(now);
        }
    }

    static void nativeMiss(ServerPlayer player, UUID session) {
        var stream = STREAMS.get(player.getUUID());
        if (stream == null || stream.viewer != player || !stream.id.equals(session) || !stream.nativeView) return;
        if (stream.frame.ready()) PortalPeek.viewFailed(player, session);
        else stream.usePrivateView();
    }

    @SubscribeEvent
    public static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        flushViewChanges(event.getServer());
        if (STREAMS.isEmpty()) return;
        int tick = event.getServer().getTickCount();
        int budget = CHUNK_BUDGET;
        var streams = new ArrayList<>(STREAMS.values());
        // Rotate the first consumer when several people start a cold view on the same tick.
        java.util.Collections.rotate(streams, tick % streams.size());
        for (Stream stream : streams) {
            if (stream.level.getServer() != event.getServer()) continue;
            if (stream.nativeView) {
                if (!stream.frame.ready() && tick - stream.began > NATIVE_OFFER_TIMEOUT) stream.usePrivateView();
                else continue;
            }
            if (!stream.frame.ready() && tick - stream.began > PREPARE_TIMEOUT) {
                Diagnostics.debug("PORTAL_PEEK_VIEW_TIMEOUT {} chunks={}", stream.id, stream.sent.size());
                PortalPeek.viewFailed(stream.viewer, stream.id);
                continue;
            }
            budget = stream.provide(Math.min(budget, 4)) + Math.max(0, budget - 4);
            if (STREAMS.get(stream.viewer.getUUID()) != stream) continue;
            if (tick % 3 == 0) stream.entities();
            if (tick % 20 == 0) stream.sync();
        }
    }

    @SubscribeEvent
    public static void stopping(ServerStoppingEvent event) {
        VIEW_CHANGES.keySet().removeIf(level -> level.getServer() == event.getServer());
        for (Stream stream : List.copyOf(STREAMS.values())) {
            if (stream.level.getServer() == event.getServer()) PortalPeek.end(stream.viewer);
        }
    }

    @SubscribeEvent
    public static void tracking(PlayerEvent.StartTracking event) {
        if (event.getEntity() instanceof ServerPlayer viewer) publishTracking(viewer, event.getTarget());
    }

    @SubscribeEvent
    public static void stopTracking(PlayerEvent.StopTracking event) {
        if (event.getEntity() instanceof ServerPlayer viewer && !tracksEntity(viewer, event.getTarget())) {
            publishTracking(viewer, event.getTarget(), false);
        }
    }

    private static void publishTracking(ServerPlayer viewer, Entity observed) { publishTracking(viewer, observed, true); }

    private static void clearTracking(ServerPlayer viewer, Entity observed) {
        if (observed.level() == viewer.level() && observed.distanceToSqr(viewer) < 64 * 64 && !observed.isRemoved()) return;
        if (!tracksEntity(viewer, observed)) publishTracking(viewer, observed, false);
    }

    private static boolean tracksEntity(ServerPlayer viewer, Entity observed) {
        Stream stream = STREAMS.get(viewer.getUUID());
        return stream != null && stream.viewer == viewer && stream.entities.get(observed.getId()) == observed;
    }

    private static void publishTracking(ServerPlayer viewer, Entity observed, boolean visible) {
        if (viewer.connection == null) return;
        if (observed instanceof ServerPlayer) {
            var body = PRESENTATIONS.get(observed.getUUID());
            if (body != null) PeekViewPackets.send(viewer, body.body(visible));
        }
        if (observed instanceof PortalEntity) {
            for (var state : PRESENTATIONS.values()) {
                if (observed == state.source) PeekViewPackets.send(viewer, state.entry(visible));
                if (observed == state.target) PeekViewPackets.send(viewer, state.exit(visible));
            }
        }
    }

    /** Let native block and light aggregation accept watched FULL chunks without ticking them. */
    public static LevelChunk viewChunkForChange(ServerLevel level, ChunkPos pos, ChunkHolder holder) {
        if (!level.getServer().isSameThread() || !tracksChunk(level, pos)) return null;
        LevelChunk chunk = level.getChunkSource().getChunkNow(pos.x, pos.z);
        if (chunk != null) VIEW_CHANGES.computeIfAbsent(level, ignored -> new IdentityHashMap<>()).put(holder, chunk);
        return chunk;
    }

    private static void flushViewChanges(MinecraftServer server) {
        if (VIEW_CHANGES.isEmpty()) return;
        // A FULL-only chunk can generate another light update during broadcast. Detach its batch
        // before sending, leaving any new updates for the next tick.
        for (ServerLevel level : List.copyOf(VIEW_CHANGES.keySet())) {
            if (level.getServer() != server) continue;
            var batch = VIEW_CHANGES.remove(level);
            for (var change : batch.entrySet()) {
                LevelChunk chunk = change.getValue();
                var source = level.getChunkSource();
                if (source.getChunkNow(chunk.getPos().x, chunk.getPos().z) == chunk) {
                    change.getKey().broadcastChanges(chunk);
                }
            }
        }
    }

    public static boolean tracksChunk(Level world, ChunkPos pos) {
        for (Stream stream : STREAMS.values()) {
            if (world == stream.level && stream.sent.contains(pos.toLong())) return true;
        }
        return false;
    }

    public static void forwardChunk(Level world, ChunkPos pos, Packet<?> packet) {
        if (!(packet instanceof ClientboundBlockUpdatePacket || packet instanceof ClientboundSectionBlocksUpdatePacket
                || packet instanceof ClientboundLightUpdatePacket || packet instanceof ClientboundBlockEntityDataPacket)) return;
        for (Stream stream : STREAMS.values()) {
            if (world == stream.level && stream.sent.contains(pos.toLong())) stream.packet(packet);
        }
    }

    public static void forwardEntity(Entity entity, Packet<?> packet) {
        if (STREAMS.isEmpty()) return;
        if (!(packet instanceof ClientboundSetEntityDataPacket || packet instanceof ClientboundUpdateAttributesPacket
                || packet instanceof ClientboundSetEquipmentPacket || packet instanceof ClientboundSetEntityMotionPacket
                || packet instanceof ClientboundEntityEventPacket || packet instanceof ClientboundDamageEventPacket
                || packet instanceof ClientboundHurtAnimationPacket || packet instanceof ClientboundAnimatePacket
                || packet instanceof ClientboundSetPassengersPacket || packet instanceof ClientboundSetEntityLinkPacket
                || packet instanceof ClientboundUpdateMobEffectPacket || packet instanceof ClientboundRemoveMobEffectPacket)) return;
        for (Stream stream : STREAMS.values()) {
            if (entity.level() == stream.level && stream.entities.get(entity.getId()) == entity) stream.packet(packet);
        }
    }

    public static void forwardWorld(MinecraftServer server, Player except, double x, double y, double z, double distance,
                                    ResourceKey<Level> dimension, Packet<?> packet) {
        if (STREAMS.isEmpty() || !server.isSameThread()) return;
        if (!(packet instanceof ClientboundSoundPacket || packet instanceof ClientboundSoundEntityPacket
                || packet instanceof ClientboundLevelEventPacket || packet instanceof ClientboundBlockDestructionPacket
                || packet instanceof ClientboundBlockEventPacket)) return;
        for (Stream stream : STREAMS.values()) {
            if (stream.level.getServer() != server || stream.level.dimension() != dimension || stream.viewer == except
                    || !stream.frame.ready() || stream.frame.eye().distanceToSqr(x, y, z) >= distance * distance) continue;
            if (packet instanceof ClientboundSoundEntityPacket sound) {
                stream.packet(new ClientboundSoundPacket(sound.getSound(), sound.getSource(), x, y, z,
                        sound.getVolume(), sound.getPitch(), sound.getSeed()));
            } else stream.packet(packet);
        }
    }
}
