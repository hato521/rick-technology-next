package cn.zzydd.mcmod.rick_technology.client.render;

import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import cn.zzydd.mcmod.rick_technology.client.PortalTransitClient;
import cn.zzydd.mcmod.rick_technology.client.screen.GearPreferences;
import cn.zzydd.mcmod.rick_technology.portal.PortalEntity;
import com.mojang.blaze3d.vertex.BufferBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;

/** The committed endpoint is already gone; only its original splash material and orientation remain. */
@Mod.EventBusSubscriber(modid = RickPortalTechnology.MOD_ID, value = Dist.CLIENT)
public final class PortalCloseSplash {
    private record Splash(PortalEntity face, Vec3 center, double began, float remaining, int duration) {}
    private static final List<Splash> splashes = new ArrayList<>();
    private static final MultiBufferSource.BufferSource buffers = MultiBufferSource.immediate(new BufferBuilder(256));

    private PortalCloseSplash() {}

    public static void start(PortalEntity face, int duration) {
        float partial = Minecraft.getInstance().getFrameTime();
        float remaining = face.captureCloseTail(partial);
        splashes.add(new Splash(face, face.apertureCenter(partial), PortalTransitClient.presentationTick() + (double)partial,
                remaining, duration));
    }

    @SubscribeEvent public static void render(RenderLevelStageEvent event) {
        if (splashes.isEmpty() || event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        var client = Minecraft.getInstance();
        double now = PortalTransitClient.presentationTick() + (double)event.getPartialTick();
        splashes.removeIf(splash -> now - splash.began >= splash.remaining + splash.duration);
        var pose = event.getPoseStack();
        boolean drew = false;
        for (Splash splash : splashes) {
            if (!splash.face.isRemoved() || client.level != splash.face.level()
                    || !event.getFrustum().isVisible(splash.face.getBoundingBox())) continue;
            float elapsed = (float)Math.max(0, now - splash.began);
            if (elapsed < splash.remaining) {
                Vec3 origin = splash.face.position().subtract(event.getCamera().getPosition());
                var dispatcher = client.getEntityRenderDispatcher();
                dispatcher.render(splash.face, origin.x, origin.y, origin.z, 0, elapsed / splash.remaining,
                        pose, buffers, dispatcher.getPackedLightCoords(splash.face, 1));
                drew = true;
                continue;
            }
            if (splash.duration == 0 || GearPreferences.quality() == 0) continue;
            Vec3 offset = splash.center.subtract(event.getCamera().getPosition());
            pose.pushPose();
            try {
                pose.translate(offset.x, offset.y, offset.z);
                PortalRenderer.orient(pose, splash.face.normal());
                float age = (elapsed - splash.remaining) / splash.duration;
                float progress = Mth.lerp(age, PortalFaceAccents.COLLAPSED, 1F);
                PortalFaceAccents.render(splash.face, pose.last().pose(), buffers, progress, false, true, 0);
                drew = true;
            } finally {
                pose.popPose();
            }
        }
        if (drew) buffers.endBatch();
    }

    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) { splashes.clear(); }
}
