package cn.zzydd.mcmod.rick_technology.mixin;

import cn.zzydd.mcmod.rick_technology.client.peek.PortalPeekClient;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = GameRenderer.class, remap = false)
abstract class PeekGameRendererMixin {
    @Mutable @Shadow @Final private Camera f_109054_; // mainCamera
    @Shadow private boolean f_109070_; // renderHand
    @Shadow @Final private LightTexture f_109074_; // lightTexture

    @Redirect(method = "m_109093_", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/GameRenderer;m_109089_(FJLcom/mojang/blaze3d/vertex/PoseStack;)V"))
    private void rick$chooseWorld(GameRenderer renderer, float partial, long deadline, PoseStack sourcePose) {
        Minecraft mc = Minecraft.getInstance();
        if (!PortalPeekClient.draw(mc, partial, (camera, hands) -> {
            Camera original = f_109054_;
            boolean renderHand = f_109070_;
            var light = (PeekLightAccess)f_109074_;
            f_109054_ = camera;
            f_109070_ = hands;
            light.rick$needsUpdate(true);
            try {
                renderer.renderLevel(partial, deadline, new PoseStack());
            } finally {
                f_109054_ = original;
                f_109070_ = renderHand;
                light.rick$needsUpdate(true);
            }
        })) renderer.renderLevel(partial, deadline, sourcePose);
    }

    @Redirect(method = "m_109089_", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;m_109087_(F)V"))
    private void rick$skipRemotePick(GameRenderer renderer, float partial) {
        if (!PortalPeekClient.inView()) renderer.pick(partial);
    }

    @Redirect(method = "m_109148_", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;m_109693_(Lnet/minecraft/client/Camera;)V"))
    private void rick$rainAtCurrentView(LevelRenderer renderer, Camera camera) {
        if (!PortalPeekClient.showing()) renderer.tickRain(camera);
    }
}
