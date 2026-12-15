package cn.zzydd.mcmod.rick_technology.client;

import cn.zzydd.mcmod.rick_technology.Diagnostics;
import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import cn.zzydd.mcmod.rick_technology.config.PortalVisualConfig;
import cn.zzydd.mcmod.rick_technology.config.PortalVisualConfig.CloseMode;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import cn.zzydd.mcmod.rick_technology.network.AimPortalPayload;
import cn.zzydd.mcmod.rick_technology.network.ClosePortalPayload;
import cn.zzydd.mcmod.rick_technology.network.ModNetworking;
import cn.zzydd.mcmod.rick_technology.network.OwnedPortalsPacket;
import cn.zzydd.mcmod.rick_technology.network.OwnedPortalsPacket.Endpoint;
import cn.zzydd.mcmod.rick_technology.network.OwnedPortalsPacket.Pair;
import cn.zzydd.mcmod.rick_technology.portal.PortalEntity;
import cn.zzydd.mcmod.rick_technology.portal.PortalFootprint;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** The owner receives geometry even for untracked doors. Looking around sends no input packets. */
@Mod.EventBusSubscriber(modid = RickPortalTechnology.MOD_ID, value = Dist.CLIENT)
public final class OwnedPortalSelection {
    public static final float FACE_RADIUS = PortalFootprint.QUAD_RADIUS * .91F;
    private static final PortalScreenProjection PROJECTION = new PortalScreenProjection();
    private static final Matrix4f VIEW = new Matrix4f();
    private static List<Pair> pairs = List.of();
    private static ClientLevel frameWorld;
    private static float partialTick;
    private static boolean projected;
    private static Pair viewTarget, aimed;
    private static UUID advertisedAim;
    private static LocalPlayer advertisedBy;

    public static void receive(OwnedPortalsPacket packet) {
        pairs = packet.pairs();
        projected = false;
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        pairs = List.of();
        frameWorld = null;
        viewTarget = null;
        aimed = null;
        projected = false;
        advertisedAim = null;
        advertisedBy = null;
    }

    @SubscribeEvent
    public static void camera(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_SKY) return;
        var mc = Minecraft.getInstance();
        VIEW.set(event.getPoseStack().last().pose());
        PROJECTION.setCamera(event.getProjectionMatrix(), VIEW, event.getCamera().getPosition(),
                mc.getWindow().getWidth() / (double)Math.max(1, mc.getWindow().getHeight()));
        frameWorld = mc.level;
        partialTick = event.getPartialTick();
        projected = false;
    }

    public static boolean applyView(ClientLevel level, PoseStack poses) {
        // Forge's AFTER_LEVEL pose contains projection effects instead of the world camera rotation.
        if (level != frameWorld) return false;
        poses.mulPoseMatrix(VIEW);
        return true;
    }

    @SubscribeEvent
    public static void updateAim(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || (mc.player.tickCount & 3) != 0) return;
        UUID next = null;
        if (mc.screen == null && mc.level == frameWorld &&
                (greenGun(mc.player.getMainHandItem()) || greenGun(mc.player.getOffhandItem()))) {
            project(mc.level);
            if (aimed != null && aimed.deadline() > mc.level.getGameTime()) next = aimed.id();
        }
        // The owner sees the current frame locally. Only changed choices reach watching clients.
        // A respawn can replace the holder without closing the connection and retained routes.
        if (advertisedBy != mc.player) {
            advertisedBy = mc.player;
            advertisedAim = null;
        }
        if (Objects.equals(advertisedAim, next)) return;
        advertisedAim = next;
        ModNetworking.channel().sendToServer(new AimPortalPayload(next));
    }

    private static boolean greenGun(ItemStack stack) {
        return stack.getItem() instanceof PortalGunItem gun && gun.tier() == PortalGunTier.RICK;
    }

    static boolean close(Minecraft mc, ClosePortalPayload.Action action) {
        if (mc.player == null || mc.level == null) return false;
        var mode = PortalVisualConfig.closeMode();
        if (mode == CloseMode.ALL) {
            Diagnostics.debug("PORTAL_CLOSE_INPUT mode=ALL");
            cn.zzydd.mcmod.rick_technology.client.snapshot.SceneCapture.closePressed(null);
            ModNetworking.channel().sendToServer(new ClosePortalPayload(null, true, action));
            return true;
        }
        var target = target(mc.level, mode);
        Diagnostics.debug("PORTAL_CLOSE_INPUT mode={} pair={}", mode, target == null ? "none" : target.id());
        if (target == null) return false;
        // TAP and the start of HOLD both pass here. Never wait for a release or actual destruction.
        cn.zzydd.mcmod.rick_technology.client.snapshot.SceneCapture.closePressed(target.id());
        ModNetworking.channel().sendToServer(new ClosePortalPayload(target.id(), false, action));
        return true;
    }

    public static long aimedDeadline(ClientLevel level) {
        if (level == null || level != frameWorld) return 0;
        project(level);
        return aimed == null ? 0 : aimed.deadline();
    }

    public static List<Pair> outlined(ClientLevel level) {
        return switch (PortalVisualConfig.outlineMode()) {
            case OFF -> List.of();
            case ALL -> pairs;
            case CURRENT -> {
                var mode = PortalVisualConfig.closeMode();
                // All-close previews only the crosshair. The view-mode fallback belongs to single-close.
                var target = mode == CloseMode.ALL ? visibleTarget(level) : target(level, mode);
                yield target == null ? List.of() : List.of(target);
            }
        };
    }

    private static Pair visibleTarget(ClientLevel level) {
        if (level != frameWorld) return null;
        project(level);
        return viewTarget;
    }

    private static Pair target(ClientLevel level, CloseMode mode) {
        if (mode == CloseMode.VIEW) {
            var visible = visibleTarget(level);
            if (visible != null) return visible;
            mode = CloseMode.NEWEST;
        }
        long now = level.getGameTime();
        Pair chosen = null;
        for (var pair : pairs) {
            if (!live(pair, now)) continue;
            if (chosen == null || (mode == CloseMode.OLDEST ? pair.order() < chosen.order() : pair.order() > chosen.order()))
                chosen = pair;
        }
        return chosen;
    }

    private static void project(ClientLevel level) {
        if (projected) return;
        projected = true;
        viewTarget = null;
        aimed = null;
        double closest = Double.POSITIVE_INFINITY;
        long now = level.getGameTime();
        var dimension = level.dimension().location();
        for (var pair : pairs) {
            if (!live(pair, now)) continue;
            double best = Double.POSITIVE_INFINITY;
            for (var endpoint : pair.endpoints()) {
                if (!dimension.equals(endpoint.dimension())) continue;
                var tracked = tracked(level, endpoint);
                if (tracked != null && tracked.phase() == PortalEntity.PHASE_CLOSING) continue;
                if (tracked == null && pair.deadline() < 0) continue;
                float scale = tracked == null ? 1 : tracked.visualScale(partialTick);
                best = Math.min(best, PROJECTION.distanceSquared(endpoint.center(), endpoint.normal(), scale * FACE_RADIUS));
            }
            if (!Double.isFinite(best)) continue;
            if (viewTarget == null || best < closest || best == closest && pair.order() > viewTarget.order()) {
                viewTarget = pair;
                closest = best;
            }
            if (best == 0 && pair.deadline() > now && (aimed == null || pair.order() > aimed.order())) aimed = pair;
        }
    }

    public static boolean live(Pair pair, long tick) {
        return pair.deadline() == -1 || pair.deadline() > tick;
    }

    public static PortalEntity tracked(ClientLevel level, Endpoint endpoint) {
        return level.getEntity(endpoint.trackingId()) instanceof PortalEntity portal
                && portal.getUUID().equals(endpoint.entityId()) ? portal : null;
    }

    private OwnedPortalSelection() {}
}
