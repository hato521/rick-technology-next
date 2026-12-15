package cn.zzydd.mcmod.rick_technology.mixin;

import cn.zzydd.mcmod.rick_technology.client.peek.PortalPeekClient;
import cn.zzydd.mcmod.rick_technology.client.snapshot.SceneCapture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.core.api.internal.ClientApi", remap = false)
abstract class PeekDistantHorizonsMixin {
    // DH's automatic LOD/fade passes use the main view's textures. During a photo,
    // renderLods rebinds the window target before solid terrain reaches the photo.
    // The independent exit likewise uses only the 5x5 real chunks it receives.
    @Inject(method = {"renderLods()V", "renderDeferredLodsForShaders()V",
            "renderFadeOpaque()V", "renderFadeTransparent()V"}, at = @At("HEAD"), cancellable = true)
    private void rick$skipDetachedPass(CallbackInfo callback) {
        if (SceneCapture.drawing() || (PortalPeekClient.inView() && !PortalPeekClient.inLocalView())) {
            callback.cancel();
        }
    }
}
