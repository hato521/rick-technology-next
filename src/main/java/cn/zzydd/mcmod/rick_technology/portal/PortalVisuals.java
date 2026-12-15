package cn.zzydd.mcmod.rick_technology.portal;

import cn.zzydd.mcmod.rick_technology.Diagnostics;

import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import cn.zzydd.mcmod.rick_technology.api.PortalLifecycle;
import cn.zzydd.mcmod.rick_technology.network.ModNetworking;
import cn.zzydd.mcmod.rick_technology.network.PortalShotPacket;
import cn.zzydd.mcmod.rick_technology.network.PortalVisualPacket;
import cn.zzydd.mcmod.rick_technology.network.PortalVisualPacket.Face;
import cn.zzydd.mcmod.rick_technology.network.PortalVisualPacket.Pressure;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.*;

/** Server-thread presentation API. Performing actors may call performance without creating a pair or a receipt. */
@Mod.EventBusSubscriber(modid=RickPortalTechnology.MOD_ID)
public final class PortalVisuals {
    public static final int TICKS = 11;
    private record Recent(int tick, PortalVisualPacket packet) {}
    private static final Map<MinecraftServer, Deque<Recent>> recent = new WeakHashMap<>();
    private PortalVisuals() {}

    static void fired(PortalLifecycle.Requested request, PortalEntity entrance) {
        if (!(entrance.level() instanceof ServerLevel level)) return;
        ServerPlayer player = request.player;
        HumanoidArm arm = request.hand == InteractionHand.MAIN_HAND ? player.getMainArm() : player.getMainArm().getOpposite();
        Vec3 side = Vec3.directionFromRotation(0, player.getYRot())
                .cross(new Vec3(0, 1, 0)).scale(arm == HumanoidArm.RIGHT ? .34 : -.34);
        Vec3 muzzle = player.getEyePosition().add(player.getLookAngle().scale(.45)).add(side).add(0, -.28, 0);
        int ticks = Math.max(1, Math.round(entrance.presentationOpeningTicks() * .31F));
        var packet = new PortalShotPacket(level.dimension().location(), muzzle, entrance.position(), entrance.style(), ticks);
        Set<ServerPlayer> viewers = new HashSet<>(level.getChunkSource().chunkMap.getPlayers(entrance.chunkPosition(), false));
        viewers.addAll(level.getChunkSource().chunkMap.getPlayers(player.chunkPosition(), false));
        viewers.add(player);
        for (ServerPlayer viewer : viewers) {
            if (viewer.connection != null) ModNetworking.channel().send(PacketDistributor.PLAYER.with(() -> viewer), packet);
        }
        Diagnostics.debug("PORTAL_DISCHARGE {} style={} flightTicks={} viewers={}",
                entrance.getUUID(), entrance.style(), ticks, viewers.size());
    }

    public static void traversed(PortalEntity entry, PortalEntity exit, Entity placed) {
        traversed(entry, exit, placed, entry.position(), normal(entry).reverse(),
                placed.getBoundingBox().getCenter(), normal(exit));
    }

    static void traversed(PortalEntity entry, PortalEntity exit, Entity placed, Vec3 entryPoint,
                          Vec3 entryMotion, Vec3 exitPoint, Vec3 exitMotion) {
        emit(entry, exit, placed, entry.style(),
                pressure(entry, entryPoint, entryMotion), pressure(exit, exitPoint, exitMotion), false,
                !(placed instanceof LivingEntity) && !(placed instanceof Boat)
                        && !(placed instanceof AbstractMinecart) && !placed.isVehicle());
    }

    public static void performance(Entity actor, Entity face, PortalStyle style) {
        Vec3 normal = Vec3.directionFromRotation(0, face.getYRot());
        performance(actor, face, style, normal, new Vec3(normal.z, 0, -normal.x), actor.getLookAngle());
    }

    /** ResidentDoor supplies the same local axes used by its detached PortalRenderer. */
    public static void performance(Entity actor, Entity face, PortalStyle style, Vec3 normal,
                                   Vec3 right, Vec3 motion) {
        if (actor.level() != face.level()) return;
        Face press = pressure(face, actor.getBoundingBox().getCenter(), normal, right, motion);
        emit(face, face, actor, style, press, press, false, false);
    }

    private static Vec3 normal(PortalEntity portal) {
        return Vec3.atLowerCornerOf(portal.normal().getNormal());
    }

    private static Face pressure(PortalEntity face, Vec3 point, Vec3 motion) {
        Vec3 normal = normal(face);
        Vec3 right = face.normal().getAxis() == Direction.Axis.Y ? new Vec3(1, 0, 0)
                : new Vec3(normal.z, 0, -normal.x);
        return pressure(face, point, normal, right, motion);
    }

    private static Face pressure(Entity face, Vec3 point, Vec3 normal, Vec3 right, Vec3 motion) {
        Vec3 offset = point.subtract(face.position());
        Vec3 up = normal.cross(right);
        float x = (float)(offset.dot(right) / PortalFootprint.QUAD_RADIUS);
        float y = (float)(offset.dot(up) / PortalFootprint.QUAD_RADIUS);
        // The centre of a large traveller can be outside the visible membrane during a legal edge crossing.
        float limit = Math.max(1, (float)Math.sqrt(x*x+y*y) / .68F);
        var force = new Pressure(x / limit, y / limit, motion.dot(normal) >= 0 ? 1 : -1);
        return new Face(face.getUUID(), face.level().dimension().location(), face.position(), force);
    }

    public static void contact(PortalEntity face, Entity actor) {
        // Only an approach gets feedback. Standing against a blocked face must not broadcast on each tick.
        if (face.crossedPassage(actor)) contactFromMovement(face, actor);
    }

    static void contactFromMovement(PortalEntity face, Entity actor) {
        Face position = Face.of(face);
        emit(face, face, actor, face.style(), position, position, true, true);
    }

    private static void emit(Entity entry, Entity exit, Entity actor, PortalStyle style,
                             Face sourceFace, Face destinationFace, boolean contact, boolean simple) {
        if (!(entry.level() instanceof ServerLevel source) || !(exit.level() instanceof ServerLevel destination)) return;
        MinecraftServer server = source.getServer();
        if (server != destination.getServer() || !server.isSameThread()) return;
        Deque<Recent> active = recent.computeIfAbsent(server, ignored -> new ArrayDeque<>());
        var ids = actor.getSelfAndPassengers().map(Entity::getUUID).toList();
        if (contact && active.stream().anyMatch(r -> r.packet.contact() && r.packet.source().id().equals(entry.getUUID())
                && r.packet.actors().contains(actor.getUUID()))) return;
        int color = entry instanceof PortalEntity portal ? portal.baseColor() : style.color();
        var packet = new PortalVisualPacket(UUID.randomUUID(), 0, style, color, contact, simple, ids, sourceFace, destinationFace);
        active.addLast(new Recent(server.getTickCount(), packet));
        Set<ServerPlayer> viewers = new HashSet<>(source.getChunkSource().chunkMap.getPlayers(entry.chunkPosition(), false));
        viewers.addAll(destination.getChunkSource().chunkMap.getPlayers(exit.chunkPosition(), false));
        actor.getSelfAndPassengers().filter(ServerPlayer.class::isInstance).map(ServerPlayer.class::cast).forEach(viewers::add);
        for (ServerPlayer viewer : viewers) send(viewer, packet);
        Diagnostics.debug("Portal visual {} style={} actor={} viewers={}",
                packet.id(), style, actor.getUUID(), viewers.size());
    }

    private static void send(ServerPlayer player, PortalVisualPacket packet) {
        ModNetworking.channel().send(PacketDistributor.PLAYER.with(() -> player), packet);
    }

    @SubscribeEvent public static void onTracking(PlayerEvent.StartTracking event) {
        if (!(event.getEntity() instanceof ServerPlayer viewer)) return;
        MinecraftServer server = viewer.server;
        Deque<Recent> events = recent.get(server);
        if (events == null) return;
        UUID tracked = event.getTarget().getUUID();
        for (Recent r : events) {
            int age = server.getTickCount() - r.tick;
            if (age >= 0 && age < TICKS && (r.packet.source().id().equals(tracked)
                    || r.packet.destination().id().equals(tracked) || r.packet.actors().contains(tracked))) {
                send(viewer, r.packet.aged(age));
            }
        }
    }

    @SubscribeEvent public static void serverTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        var events = recent.get(event.getServer());
        if (events == null) return;
        int now = event.getServer().getTickCount();
        while (!events.isEmpty() && now - events.getFirst().tick >= TICKS) events.removeFirst();
    }

    @SubscribeEvent public static void stopped(ServerStoppedEvent event) { recent.remove(event.getServer()); }
}
