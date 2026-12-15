package cn.zzydd.mcmod.rick_technology.mixin;

import cn.zzydd.mcmod.rick_technology.client.snapshot.SceneCapture;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = LevelRenderer.class, remap = false)
abstract class SnapshotLevelMixin {
    // The normal camera and lightmap are ready. This is before the first clear and all world draws,
    // but after Oculus attaches its per-frame pipeline to this renderer at HEAD.
    @Inject(method = "m_109599_", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/systems/RenderSystem;setShaderGameTime(JF)V", shift = At.Shift.AFTER))
    private void rick$takePhoto(PoseStack pose, float partial, long time, boolean outline, Camera camera,
            GameRenderer renderer, LightTexture light, Matrix4f projection, CallbackInfo callback) {
        SceneCapture.frame((LevelRenderer)(Object)this, partial);
    }
}
