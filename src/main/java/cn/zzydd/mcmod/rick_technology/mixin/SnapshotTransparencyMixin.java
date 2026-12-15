package cn.zzydd.mcmod.rick_technology.mixin;

import cn.zzydd.mcmod.rick_technology.client.snapshot.SceneCapture;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = Minecraft.class, remap = false)
abstract class SnapshotTransparencyMixin {
    // Fabulous redirects water/entities into window-sized auxiliary targets. Keep only our own
    // offscreen draw in one color/depth target without changing the player's graphics settings.
    @Inject(method = "m_91085_", at = @At("HEAD"), cancellable = true)
    private static void rick$photoTransparency(CallbackInfoReturnable<Boolean> callback) {
        if (SceneCapture.drawing()) callback.setReturnValue(false);
    }
}
