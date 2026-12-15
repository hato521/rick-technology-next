package cn.zzydd.mcmod.rick_technology.client.render;

import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import cn.zzydd.mcmod.rick_technology.network.PortalShotPacket;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;

import java.util.ArrayDeque;
import java.util.Deque;

/** A bounded client-only batch. Opening a pair adds neither a projectile entity nor a ticking emitter. */
@Mod.EventBusSubscriber(modid = RickPortalTechnology.MOD_ID, value = Dist.CLIENT)
public final class PortalShotRenderer {
    private static final int MAX_FLIGHTS = 32;
    private static final int RING_STEPS = 16;
    private static final Vec3 UP = new Vec3(0, 1, 0);
    private static final Vec3 EAST = new Vec3(1, 0, 0);
    private static final Deque<Flight> flights = new ArrayDeque<>();
    private static ClientLevel world;

    private record Flight(PortalShotPacket cue, long began, int ticks, AABB bounds, Vec3 direction,
                          Vec3 ringRight, Vec3 ringUp) {}

    private PortalShotRenderer() {}

    public static void receive(PortalShotPacket packet) {
        sync(Minecraft.getInstance().level);
        if (world == null || !world.dimension().location().equals(packet.dimension())) return;
        Vec3 direction = packet.face().subtract(packet.muzzle()).normalize();
        if (direction.lengthSqr() == 0) return;
        Vec3 right = direction.cross(Math.abs(direction.y) > .94 ? EAST : UP).normalize();
        if (flights.size() == MAX_FLIGHTS) flights.removeFirst();
        flights.addLast(new Flight(packet, world.getGameTime(), Mth.clamp(packet.flightTicks(), 1, 62),
                new AABB(packet.muzzle(), packet.face()).inflate(.55), direction, right, right.cross(direction)));
    }

    private static void sync(ClientLevel current) {
        if (world != current) {
            world = current;
            flights.clear();
        }
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        var client = Minecraft.getInstance();
        sync(client.level);
        if (world == null || flights.isEmpty()) return;
        long now = world.getGameTime();
        flights.removeIf(flight -> now - flight.began >= flight.ticks + 4);
        if (flights.isEmpty()) return;
        var buffers = client.renderBuffers().bufferSource();
        var pose = event.getPoseStack().last().pose();
        Vec3 eye = event.getCamera().getPosition();
        VertexConsumer out = null;
        for (Flight flight : flights) {
            if (!event.getFrustum().isVisible(flight.bounds)) continue;
            if (out == null) out = buffers.getBuffer(PortalFxGeometry.TYPE);
            float age = now - flight.began + event.getPartialTick();
            paint(out, pose, flight, eye, age);
        }
        if (out != null) buffers.endBatch(PortalFxGeometry.TYPE);
    }

    private static void paint(VertexConsumer out, Matrix4f pose, Flight flight, Vec3 eye, float age) {
        Vec3 start = flight.cue.muzzle().subtract(eye);
        Vec3 end = flight.cue.face().subtract(eye);
        int color = flight.cue.style().color();
        int highlight = PortalFxGeometry.highlight(color);
        float travel = Mth.clamp(age / flight.ticks, 0, 1);
        Vec3 head = start.lerp(end, travel);
        Vec3 sideways = flight.direction.cross(head).normalize();
        if (sideways.lengthSqr() == 0) sideways = flight.ringRight;

        if (age < 2.5F) {
            float flash = Mth.clamp(1 - age / 2.5F, 0, 1);
            Vec3 tip = start.add(flight.direction.scale(.27));
            PortalFxGeometry.strip(out, pose, start, tip, sideways.scale(.105 * flash), color,
                    (int)(239 * flash), 0);
            PortalFxGeometry.strip(out, pose, start, tip, sideways.scale(.039 * flash), highlight,
                    (int)(255 * flash), 0);
        }
        if (travel < 1) {
            Vec3 tail = head.add(flight.direction.scale(-Math.min(start.distanceTo(head), .50 + travel * .70)));
            Vec3 tip = head.add(flight.direction.scale(.17));
            PortalFxGeometry.strip(out, pose, tail, head, sideways.scale(.10), color, 0, 171);
            PortalFxGeometry.strip(out, pose, tail, head, sideways.scale(.034), highlight, 0, 240);
            PortalFxGeometry.strip(out, pose, head, tip, sideways.scale(.055), highlight, 230, 0);
        }
        for (int i = 0; i < 5; i++) {
            float position = .10F + .177F * i;
            float ringAge = age - position * flight.ticks;
            if (ringAge < 0 || ringAge >= 3.5F) continue;
            float radius = .042F + .041F * ringAge + .024F * i;
            ring(out, pose, start.lerp(end, position), flight, radius, color,
                    Math.round(200 * (1 - ringAge / 3.5F)));
        }
    }

    private static void ring(VertexConsumer out, Matrix4f pose, Vec3 center, Flight flight, float radius,
                             int color, int alpha) {
        Vec3 oldPoint = center.add(flight.ringRight.scale(radius));
        for (int i = 1; i <= RING_STEPS; i++) {
            float angle = i * (Mth.TWO_PI / RING_STEPS);
            Vec3 radial = flight.ringRight.scale(Mth.cos(angle)).add(flight.ringUp.scale(Mth.sin(angle)));
            Vec3 newPoint = center.add(radial.scale(radius));
            PortalFxGeometry.strip(out, pose, oldPoint, newPoint, radial.scale(.014), color, alpha, alpha);
            oldPoint = newPoint;
        }
    }
}
