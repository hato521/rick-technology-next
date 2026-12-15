package cn.zzydd.mcmod.rick_technology.client.peek;

import cn.zzydd.mcmod.rick_technology.Diagnostics;
import cn.zzydd.mcmod.rick_technology.client.ShaderPackState;
import cn.zzydd.mcmod.rick_technology.client.snapshot.SceneCapture;
import cn.zzydd.mcmod.rick_technology.client.snapshot.SnapshotClient;
import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import cn.zzydd.mcmod.rick_technology.mixin.PeekClientConnectionAccess;
import cn.zzydd.mcmod.rick_technology.mixin.PeekClientWorldAccess;
import cn.zzydd.mcmod.rick_technology.mixin.PeekLevelRendererAccess;
import cn.zzydd.mcmod.rick_technology.portal.PortalPeek;
import cn.zzydd.mcmod.rick_technology.portal.peek.PeekViewPackets;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.culling.Frustum;
import io.netty.buffer.Unpooled;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.fml.ModList;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Detached world and camera; all authoritative movement and inventory remain in Minecraft's main world. */
@Mod.EventBusSubscriber(modid = RickPortalTechnology.MOD_ID, value = Dist.CLIENT)
public final class PortalPeekClient {
    private static View view;
    private static boolean inView;
    private static final Map<UUID, UUID> BODY = new LinkedHashMap<>();
    private static final Map<UUID, Map<UUID, Spring>> SPRINGS = new LinkedHashMap<>();
    private static long tick;

    private PortalPeekClient() {}

    private static final class Spring {
        final PeekViewPackets.Spring packet;
        final long changed, released;
        final float previous;
        cn.zzydd.mcmod.rick_technology.client.render.PortalHeadContact contact;
        Spring(PeekViewPackets.Spring packet, long changed, float previous, long released) {
            this.packet=packet; this.changed=changed; this.previous=previous; this.released=released;
        }
        float distance(float partial) {
            return changed == tick ? Mth.lerp(partial, previous, packet.stroke()) : packet.stroke();
        }
    }

    private static cn.zzydd.mcmod.rick_technology.entity.PortalPeekHead drawnHead(PeekViewPackets.Spring spring) {
        var level = Minecraft.getInstance().level;
        return level != null && spring.outlet() && level.getEntity(spring.headEntityId())
                instanceof cn.zzydd.mcmod.rick_technology.entity.PortalPeekHead head
                && head.displaysObservation(spring.session()) ? head : null;
    }

    public static boolean active() { return view != null; }
    public static boolean showing() { return view != null && view.ack && !view.nativeMiss; }
    public static boolean inView() { return inView; }
    /** A late cancellation may belong to a previous view of this same door. */
    public static void skipPhoto(UUID session) {
        if (view != null && session.equals(view.id())) view.skipPhoto = true;
    }
    /** Only the detached world's real draw can service a remote photo, never the body or native view. */
    public static UUID snapshotSession() {
        return inView && view != null && !view.open.nativeView() && view.sceneReady ? view.id() : null;
    }
    /** The detached stream's outer ring supplies neighbor data for the inner meshes. It may be
     * drawn if available, but requiring its own neighbors would wait forever for an unsent ring. */
    public static boolean snapshotInterior(int x, int z) {
        if (!inView || view == null || view.open.nativeView()) return true;
        return Math.abs(x - view.open.chunkX()) < view.open.radius()
                && Math.abs(z - view.open.chunkZ()) < view.open.radius();
    }
    public static boolean inLocalView() { return inView && view != null && view.open.nativeView(); }
    public static boolean showingLocalView() { return showing() && view.open.nativeView(); }
    public static boolean headHidden(UUID actor) {
        var player = Minecraft.getInstance().player;
        return BODY.containsKey(actor) || inLocalView() && player != null && actor.equals(player.getUUID());
    }
    public static boolean hideLocalHead(UUID player) {
        Minecraft mc = Minecraft.getInstance();
        return inView && mc.player != null && mc.player.getUUID().equals(player)
                && (mc.options.getCameraType().isFirstPerson() || view.camera.eye.distanceToSqr(view.camera.getPosition()) < .35 * .35);
    }
    public static int renderDistance(int actual) {
        return inView && !inLocalView() ? Math.min(actual, cn.zzydd.mcmod.rick_technology.portal.peek.PortalPeekView.RADIUS + 1) : actual;
    }

    public static Vec3 renderEye() { return inView && view != null ? view.frame.eye() : null; }

    public static void receive(Object packet) {
        if (packet instanceof PeekViewPackets.Body body) {
            if (body.hidden()) BODY.put(body.player(), body.session());
            else BODY.remove(body.player(), body.session());
        } else if (packet instanceof PeekViewPackets.Spring spring) {
            var springs = SPRINGS.computeIfAbsent(spring.portal(), ignored -> new LinkedHashMap<>());
            Spring before = springs.get(spring.session());
            if (spring.held() && (before == null || before.released < 0)) {
                // A later tracking snapshot arrives at its actual stroke. Nearby observers interpolate
                // exactly the same previous/current server samples as the tracked head.
                float previous = before == null ? spring.stroke() : before.distance(0);
                if (before == null || !before.packet.equals(spring))
                    springs.put(spring.session(), new Spring(spring, tick, previous, -1));
            } else if (!spring.held() && before != null && before.released < 0) {
                var head = drawnHead(spring);
                float last = head == null ? before.packet.stroke() : head.displayedStroke(Minecraft.getInstance().getFrameTime());
                Spring release = new Spring(spring, tick, last, tick);
                release.contact = before.contact;
                springs.put(spring.session(), release);
            }
        } else if (packet instanceof PeekViewPackets.Begin begin) {
            cancel();
            Minecraft mc = Minecraft.getInstance();
            if (mc.level != null && mc.getConnection() != null) {
                view = new View(mc, begin);
                Diagnostics.debug("PORTAL_PEEK_CLIENT_SCENE_OPEN {} dimension={}", begin.session(), begin.dimension());
            }
        } else if (view != null) {
            if (packet instanceof PeekViewPackets.End end && view.id().equals(end.session())) cancel();
            else if (packet instanceof PeekViewPackets.Frame frame && view.id().equals(frame.session())) view.frame = frame;
            else if (packet instanceof PeekViewPackets.Sync sync && view.id().equals(sync.session())) view.sync(sync);
            else if (packet instanceof PeekViewPackets.Data data && view.id().equals(data.session())) view.receive(data);
        }
    }

    public static List<cn.zzydd.mcmod.rick_technology.client.PortalTransitClient.Dent> dents(UUID id, float partial) {
        var springs = SPRINGS.get(id);
        if (springs == null) return List.of();
        var dents = new ArrayList<cn.zzydd.mcmod.rick_technology.client.PortalTransitClient.Dent>(springs.size());
        for (Spring entry : springs.values()) {
            float elapsed = entry.released < 0 ? 0 : tick - entry.released + partial;
            if (elapsed >= 9.5F) continue;
            float distance = entry.released < 0 ? entry.distance(partial) : entry.previous;
            var p = entry.packet.pressure();
            float x = p.x(), y = p.y();
            var world = Minecraft.getInstance().level;
            var face = world != null && world.getEntity(entry.packet.faceEntityId())
                    instanceof cn.zzydd.mcmod.rick_technology.portal.PortalEntity portal ? portal : null;
            Vec3 normal = face == null ? Vec3.ZERO : Vec3.atLowerCornerOf(face.normal().getNormal());
            Vec3 right = normal.y != 0 ? new Vec3(1,0,0) : new Vec3(normal.z,0,-normal.x);
            Vec3 up = normal.cross(right);
            float radius = cn.zzydd.mcmod.rick_technology.portal.PortalFootprint.QUAD_RADIUS;
            if (face != null) {
                Vec3 offset = face.apertureCenter(partial).subtract(face.position());
                x -= (float)(offset.dot(right) / radius);
                y -= (float)(offset.dot(up) / radius);
            }
            if (entry.packet.outlet() && entry.released < 0) {
                var head = drawnHead(entry.packet);
                // Vanilla entity tracking and the custom stream arrive on different ticks. Sample
                // the actual head renderer's pose so the liquid cannot lead it through the skull.
                if (head == null) continue;
                distance = head.displayedStroke(partial);
                if (face != null) {
                    Vec3 centre = face.apertureCenter(partial);
                    Vec3 offset = head.displayedSurface(partial).subtract(centre);
                    x = (float)(offset.dot(right) / radius);
                    y = (float)(offset.dot(up) / radius);
                    entry.contact = cn.zzydd.mcmod.rick_technology.client.render.PortalHeadContact.at(
                            head,centre,right,up,normal.scale(p.sign()),partial);
                }
            }
            float fraction = (float)(distance / cn.zzydd.mcmod.rick_technology.portal.PortalPeekSurface.EXIT_STROKE);
            float motion = entry.released < 0 ? 1F : elapsed < 4.5F
                    ? Mth.cos(elapsed * Mth.HALF_PI / 4.5F)
                    : (-.31F / .97F) * Mth.sin((elapsed - 4.5F) * Mth.PI / 5F);
            boolean outlet = entry.packet.outlet();
            float depth = outlet ? distance :
                    (float)cn.zzydd.mcmod.rick_technology.portal.PortalPeekSurface.ENTRY_STROKE * fraction;
            float pull = (outlet ? .35F : .26F) * fraction;
            dents.add(new cn.zzydd.mcmod.rick_technology.client.PortalTransitClient.Dent(
                    x, y, p.sign() * depth * motion, pull * motion, outlet, entry.released < 0,entry.contact,p.sign()*motion));
        }
        return dents;
    }

    public static Camera soundCamera(Camera ordinary) {
        return showing() && view.camera.isInitialized() ? view.audioCamera : ordinary;
    }

    public static ClientLevel soundLevel(Camera camera, ClientLevel ordinary) {
        return view != null && camera == view.audioCamera ? view.level : ordinary;
    }

    /** Sound Physics clones the detached level on its tick. Its origin belongs to the exit. */
    public static Vec3 detachedSoundOrigin() {
        return inView && view != null && !view.open.nativeView() ? view.frame.eye() : null;
    }

    public static void cancel() {
        if (view == null) return;
        View old = view;
        view = null;
        old.close();
    }

    @SubscribeEvent
    public static void endTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.isPaused()) return;
        ++tick;
        SPRINGS.values().removeIf(values -> {
            values.values().removeIf(spring -> spring.released >= 0 && tick - spring.released >= 10);
            return values.isEmpty();
        });
        if (view == null) return;
        if (mc.level != view.bodyWorld || mc.player == null || mc.player.isDeadOrDying()) {
            cancel();
            return;
        }
        view.tick(mc);
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        cancel();
        BODY.clear();
        SPRINGS.clear();
    }

    public interface Draw {
        void render(Camera camera, boolean hands);
    }

    /** Invoked only inside a world render. Main world references are restored even if a renderer throws. */
    public static boolean draw(Minecraft mc, float partial, Draw draw) {
        View current = view;
        if (current == null || mc.getOverlay() != null || mc.level != current.bodyWorld) return false;
        boolean visible = current.sceneReady;
        if (current.open.nativeView()) {
            if (!current.nativeHasTerrain()) {
                if (!current.nativeMiss) {
                    current.nativeMiss = true;
                    PeekViewPackets.nativeMiss(current.id());
                }
                return false;
            }
            if (current.nativeMiss) return false;
            current.sceneReady = visible = true;
        }
        if (!visible && !current.receivedAll()) return false;
        current.camera.prepare(current, mc, partial);
        if (!visible) {
            // Mesh preparation must not run a second world pass or replace the main target.
            // Shader packs keep depth attachments and previous-frame data across world draws.
            current.withWorld(mc, () -> current.prepareTerrain(mc, partial));
            return false;
        }
        current.audioCamera.prepare(current, mc, partial);
        current.audioCamera.setup(current.level, mc.player, false, false, partial);
        var ordinaryHit = mc.hitResult;
        var ordinaryCrosshair = mc.crosshairPickEntity;
        mc.hitResult = null;
        mc.crosshairPickEntity = null;
        try {
            current.withWorld(mc, () -> {
                // Stage the real exit before the first visible frame. The server may accept it
                // only after the existing ready handshake succeeds for this exact stream.
                if (!current.ack && !current.open.nativeView() && !current.skipPhoto) {
                    var outward = current.frame.exitNormal();
                    Vec3 look = outward.getAxis().isVertical() ? new Vec3(0, 1, 0)
                            : Vec3.atLowerCornerOf(outward.getNormal());
                    SnapshotClient.stagePeek(current.id(), current.open.dimension(), current.frame.eye(), look);
                }
                draw.render(current.camera, false);
            });
        } finally {
            mc.hitResult = ordinaryHit;
            mc.crosshairPickEntity = ordinaryCrosshair;
        }
        ++current.renderedFrames;
        if (!current.ack) {
            // The first ordinary framebuffer draw is the earliest point at
            // which the server can safely create a damageable exit head.
            current.ack = true;
            PeekViewPackets.ready(current.id(), current.open.nativeView());
            Diagnostics.debug("PORTAL_PEEK_CLIENT_SCENE_READY {} chunks={} native={}", current.id(), current.chunks.size(), current.open.nativeView());
        }
        return true;
    }

    @SubscribeEvent
    public static void sampleTerrain(RenderLevelStageEvent event) {
        // Sample inside the actual terrain pass. Outside withWorld the global renderer
        // and camera already point back at the body. Off-screen shadow passes may fire too.
        View current = view;
        if (!inView || current == null || current.solidSampled || !Diagnostics.isDetailed()
                || event.getStage() != RenderLevelStageEvent.Stage.AFTER_SOLID_BLOCKS
                || event.getCamera() != current.camera) return;
        current.solidSampled = true;
        var mc = Minecraft.getInstance();
        int fbo = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int depth = fbo == 0 ? 0 : GL30.glGetFramebufferAttachmentParameteri(GL30.GL_DRAW_FRAMEBUFFER,
                GL30.GL_DEPTH_ATTACHMENT, GL30.GL_FRAMEBUFFER_ATTACHMENT_OBJECT_NAME);
        Diagnostics.debug("PORTAL_PEEK_SOLID session={} native={} camera={} body={} sectionReady={} terrain={} shader={} acedium={} drawFbo={} depthAttachment={} mainDepth={} preparationFrames={}",
                current.id(), current.open.nativeView(), current.camera.getPosition(), mc.player.position(),
                current.compiledAtEye(), current.renderer.getChunkStatistics(), ShaderPackState.active(),
                acediumState(), fbo, depth, mc.getMainRenderTarget().getDepthTextureId(), current.preparationFrames);
    }

    private static String acediumState() {
        if (!ModList.get().isLoaded("acedium")) return "absent";
        try {
            // Only read the 0.2.7 runtime flag for this diagnostic. Shader changes can switch its backend.
            Class<?> type = Class.forName("me.cortex.nvidium.Nvidium", false, PortalPeekClient.class.getClassLoader());
            return Boolean.toString(type.getField("IS_ENABLED").getBoolean(null));
        } catch (ReflectiveOperationException | LinkageError | SecurityException unavailable) {
            return "unknown";
        }
    }

    private static final class View {
        private final PeekViewPackets.Begin open;
        private final ClientLevel bodyWorld;
        private final ClientLevel level;
        private final LevelRenderer renderer;
        private final PeekCamera camera = new PeekCamera();
        private final PeekCamera audioCamera = new PeekCamera();
        private final ArmorStand anchor;
        private final Set<Long> chunks = new HashSet<>();
        private final List<SoundInstance> sounds = new ArrayList<>();
        private PeekViewPackets.Frame frame;
        private Vec3 lastEye;
        private Vec3 currentEye;
        private int preparationFrames;
        private boolean solidSampled;
        private FriendlyByteBuf assembled;
        private int nextFragmentType;
        private int renderedFrames;
        private boolean sceneReady;
        private boolean skipPhoto;
        private boolean ack;
        private boolean nativeMiss;
        private SoundEvent ambientEvent;
        private SoundInstance ambience;

        View(Minecraft mc, PeekViewPackets.Begin open) {
            this.open = open;
            this.frame = open.frame();
            lastEye = currentEye = frame.eye();
            bodyWorld = mc.level;
            if (open.nativeView()) {
                level = bodyWorld;
                renderer = mc.levelRenderer;
                anchor = new ArmorStand(EntityType.ARMOR_STAND, level);
                anchor.noPhysics = true;
                return;
            }
            var listener = mc.getConnection();
            var type = listener.registryAccess().registryOrThrow(Registries.DIMENSION_TYPE)
                    .getHolderOrThrow(ResourceKey.create(Registries.DIMENSION_TYPE, open.type()));
            var dimension = ResourceKey.create(Registries.DIMENSION, open.dimension());
            renderer = new LevelRenderer(mc, mc.getEntityRenderDispatcher(), mc.getBlockEntityRenderDispatcher(), mc.renderBuffers());
            level = new ClientLevel(listener, new ClientLevel.ClientLevelData(Difficulty.NORMAL, false, open.flat()),
                    dimension, type, open.radius() + 1, open.radius(), mc::getProfiler, renderer, open.debug(), open.seed());
            level.getChunkSource().updateViewCenter(open.chunkX(), open.chunkZ());
            withWorld(mc, () -> renderer.setLevel(level));
            anchor = new ArmorStand(EntityType.ARMOR_STAND, level);
            anchor.noPhysics = true;
        }

        UUID id() { return open.session(); }
        boolean receivedAll() {
            int width = 2 * open.radius() + 1;
            return chunks.size() == width * width && level.isLightUpdateQueueEmpty();
        }

        boolean compiledAtEye() {
            return renderer.isChunkCompiled(BlockPos.containing(frame.eye()));
        }

        boolean nativeHasTerrain() {
            if (!level.dimension().location().equals(open.dimension())) return false;
            var eye = BlockPos.containing(frame.eye());
            if (ack) return level.getChunkSource().getChunk(eye.getX() >> 4, eye.getZ() >> 4,
                    ChunkStatus.FULL, false) != null;
            var chunkBounds = new AABB(frame.portal(), frame.portal()).inflate(.5);
            if (level.getEntitiesOfClass(cn.zzydd.mcmod.rick_technology.portal.PortalEntity.class, chunkBounds,
                    portal -> portal.getUUID().equals(open.target())).isEmpty()) return false;
            int x = eye.getX() >> 4, z = eye.getZ() >> 4;
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    var chunk = level.getChunkSource().getChunk(x + dx, z + dz, ChunkStatus.FULL, false);
                    if (chunk == null || chunk.isEmpty()) return false;
                }
            }
            return level.isLightUpdateQueueEmpty() && renderer.isChunkCompiled(eye);
        }

        void prepareTerrain(Minecraft mc, float partial) {
            camera.setup(level, mc.player, false, false, partial);
            var pose = new PoseStack();
            pose.mulPose(Axis.XP.rotationDegrees(camera.getXRot()));
            pose.mulPose(Axis.YP.rotationDegrees(camera.getYRot() + 180));
            var position = camera.getPosition();
            var frustum = new Frustum(pose.last().pose(), mc.gameRenderer.getProjectionMatrix(mc.options.fov().get()));
            frustum.prepare(position.x, position.y, position.z);
            var meshes = (PeekLevelRendererAccess)renderer;
            level.getLightEngine().runLightUpdates();
            meshes.rick$setupTerrain(camera, frustum, false, mc.player.isSpectator());
            meshes.rick$compileTerrain(camera);
            ++preparationFrames;
            sceneReady = compiledAtEye() && renderer.hasRenderedAllChunks();
        }

        void sync(PeekViewPackets.Sync sync) {
            if (open.nativeView()) return;
            level.setGameTime(sync.gameTime());
            level.setDayTime(sync.dayTime());
            level.setRainLevel(sync.rain());
            level.setThunderLevel(sync.thunder());
            level.getLevelData().setRaining(sync.rain() > .001F);
        }

        void tick(Minecraft mc) {
            lastEye = currentEye;
            currentEye = frame.eye();
            if (open.nativeView()) {
                if (ack && !nativeMiss) renderer.tickRain(audioCamera);
                return;
            }
            withWorld(mc, () -> {
                // The native light update tasks refer to their packet listener's current
                // level when they run, not when ClientboundLevelChunkWithLight is handled.
                level.pollLightUpdates();
                level.tick(() -> true);
                level.tickEntities();
                renderer.tick();
            });
            if (!showing()) return;
            sounds.removeIf(sound -> !mc.getSoundManager().isActive(sound));
            var pos = BlockPos.containing(frame.eye());
            var event = level.getBiome(pos).value().getAmbientLoop().map(h -> h.value()).orElse(null);
            if (event != ambientEvent) {
                if (ambience != null) mc.getSoundManager().stop(ambience);
                ambientEvent = event;
                ambience = event == null ? null : new SimpleSoundInstance(event.getLocation(), SoundSource.AMBIENT, 1, 1,
                        RandomSource.create(), true, 0, SoundInstance.Attenuation.NONE, 0, 0, 0, true);
                if (ambience != null) mc.getSoundManager().play(ambience);
            }
            withWorld(mc, () -> {
                level.animateTick(pos.getX(), pos.getY(), pos.getZ());
                renderer.tickRain(audioCamera);
            });
        }

        void receive(PeekViewPackets.Data data) {
            if (open.nativeView()) return;
            if (data.size() < 0 || data.size() > PeekViewPackets.PACKET_LIMIT || data.offset() < 0
                    || data.offset() > data.size() || data.bytes().length > data.size() - data.offset()) return;
            if (data.offset() == 0) {
                if (assembled != null) assembled.release();
                assembled = new FriendlyByteBuf(Unpooled.buffer(data.size()));
                nextFragmentType = data.type();
            }
            if (assembled == null || nextFragmentType != data.type() || assembled.writerIndex() != data.offset()) return;
            assembled.writeBytes(data.bytes());
            if (assembled.writerIndex() != data.size()) return;
            try {
                Packet<?> packet = ConnectionProtocol.PLAY.createPacket(PacketFlow.CLIENTBOUND, data.type(), assembled);
                if (packet != null && !assembled.isReadable()) dispatch(packet);
            } finally {
                assembled.release();
                assembled = null;
            }
        }

        @SuppressWarnings("unchecked")
        private void dispatch(Packet<?> worldPacket) {
            Minecraft mc = Minecraft.getInstance();
            var listener = mc.getConnection();
            if (listener == null) return;
            // The Forge spawn handler uses the active ClientLevel and executes immediately on this client thread.
            if (worldPacket instanceof ClientboundCustomPayloadPacket custom && !PeekViewPackets.isForgeSpawn(custom)) return;
            if (worldPacket instanceof ClientboundSoundPacket sound) {
                if (!showing()) return;
                var instance = new SimpleSoundInstance(sound.getSound().value(), sound.getSource(), sound.getVolume(),
                        sound.getPitch(), RandomSource.create(sound.getSeed()), sound.getX(), sound.getY(), sound.getZ());
                mc.getSoundManager().play(instance);
                sounds.add(instance);
                return;
            }
            withWorld(mc, () -> ((Packet<ClientGamePacketListener>)worldPacket).handle(listener));
            if (worldPacket instanceof ClientboundLevelChunkWithLightPacket chunk) {
                chunks.add(ChunkPos.asLong(chunk.getX(), chunk.getZ()));
            }
        }

        void withWorld(Minecraft mc, Runnable action) {
            if (open.nativeView()) {
                boolean previousScope = inView;
                inView = true;
                try { action.run(); }
                finally { inView = previousScope; }
                return;
            }
            var access = (PeekClientWorldAccess)mc;
            var previous = mc.level;
            var previousRenderer = mc.levelRenderer;
            var connection = (PeekClientConnectionAccess)mc.getConnection();
            var previousConnectionLevel = connection == null ? null : connection.rick$level();
            boolean previousScope = inView;
            inView = true;
            mc.level = level;
            access.rick$renderer(renderer);
            if (connection != null) connection.rick$level(level);
            mc.getEntityRenderDispatcher().setLevel(level);
            try {
                action.run();
            } finally {
                mc.getEntityRenderDispatcher().setLevel(previous);
                if (connection != null) connection.rick$level(previousConnectionLevel);
                access.rick$renderer(previousRenderer);
                mc.level = previous;
                inView = previousScope;
            }
        }

        void close() {
            if (!open.nativeView()) SceneCapture.endPeek(id());
            Diagnostics.debug("PORTAL_PEEK_CLIENT_SCENE_RELEASE {} chunks={} ready={} completedFrames={} preparationFrames={} sampledSolid={}", id(),
                    chunks.size(), ack, renderedFrames, preparationFrames, solidSampled);
            if (open.nativeView()) return;
            Minecraft mc = Minecraft.getInstance();
            for (SoundInstance sound : sounds) mc.getSoundManager().stop(sound);
            if (ambience != null) mc.getSoundManager().stop(ambience);
            if (assembled != null) assembled.release();
            renderer.setLevel(null);
            var meshes = (PeekLevelRendererAccess)renderer;
            for (var buffer : new com.mojang.blaze3d.vertex.VertexBuffer[]{
                    meshes.rick$stars(), meshes.rick$sky(), meshes.rick$dark(), meshes.rick$clouds()}) {
                if (buffer != null) buffer.close();
            }
            renderer.close();
            mc.getEntityRenderDispatcher().setLevel(mc.level);
            level.invalidateCaps();
            MinecraftForge.EVENT_BUS.post(new LevelEvent.Unload(level));
        }
    }

    private static final class PeekCamera extends Camera {
        private Vec3 eye = Vec3.ZERO;
        private Vec3 look = new Vec3(0, 0, 1);
        private Vec3 normal = look;
        private Vec3 portal = Vec3.ZERO;
        private ArmorStand anchor;
        private boolean detached;

        @Override public boolean isDetached() { return detached; }

        void prepare(View view, Minecraft mc, float partial) {
            var frame = view.frame;
            eye = view.lastEye.lerp(view.currentEye, partial);
            portal = frame.portal();
            normal = Vec3.atLowerCornerOf(frame.exitNormal().getNormal());
            look = PortalPeek.clampLook(frame.map(mc.player.getViewVector(partial)).normalize(),
                    normal, frame.axisX(), frame.axisZ());
            anchor = view.anchor;
            anchor.setPos(eye);
            anchor.setOldPosAndRot();
        }

        @Override
        public void setup(net.minecraft.world.level.BlockGetter level, net.minecraft.world.entity.Entity entity,
                          boolean detached, boolean mirrored, float partial) {
            // Keep vanilla player effects available to fog/Forge camera callbacks.
            // Only the display coordinates below change worlds.
            super.setup(level, entity, false, false, partial);
            this.detached = detached;
            Vec3 position = eye;
            Vec3 direction = mirrored ? look.reverse() : look;
            if (detached) {
                Vec3 offset = look.scale(mirrored ? 4 : -4);
                double outward = eye.add(offset).subtract(portal).dot(normal);
                boolean shoulder = false;
                if (outward < .15) {
                    // Slide along the safe side instead of pinning a wall-facing F5 camera
                    // inside the head model when the usual backwards arm crosses the portal.
                    offset = offset.add(normal.scale(.15 - outward));
                    if (offset.lengthSqr() < .65 * .65) {
                        Vec3 up = Math.abs(normal.y) < .5 ? new Vec3(0, 1, 0)
                                : new Vec3(look.x, 0, look.z);
                        if (up.lengthSqr() < .01) up = new Vec3(1, 0, 0);
                        offset = offset.add(up.normalize().scale(1.15));
                        shoulder = true;
                    }
                }
                Vec3 clipped = clipWorld(level, offset);
                position = eye.add(clipped);
                if (clipped.lengthSqr() > .01) {
                    if (mirrored) direction = clipped.reverse().normalize();
                    else if (shoulder) direction = look.scale(3).subtract(clipped).normalize();
                }
            }
            setPosition(position);
            setRotation((float)Math.toDegrees(Math.atan2(-direction.x, direction.z)),
                    (float)Math.toDegrees(Math.atan2(-direction.y, Math.sqrt(direction.horizontalDistanceSqr()))));
        }

        private Vec3 clipWorld(net.minecraft.world.level.BlockGetter world, Vec3 offset) {
            double distance = offset.length();
            if (distance < 1e-5) return Vec3.ZERO;
            double allowed = 1;
            for (int i = 0; i < 8; i++) {
                Vec3 corner = new Vec3((i & 1) == 0 ? -.09 : .09, (i & 2) == 0 ? -.09 : .09,
                        (i & 4) == 0 ? -.09 : .09);
                Vec3 start = eye.add(corner);
                var hit = world.clip(new ClipContext(start, start.add(offset), ClipContext.Block.VISUAL,
                        ClipContext.Fluid.NONE, anchor));
                if (hit.getType() != HitResult.Type.MISS) {
                    allowed = Math.min(allowed, Math.max(0, (start.distanceTo(hit.getLocation()) - .08) / distance));
                }
            }
            return offset.scale(allowed);
        }

    }
}
