package cn.zzydd.mcmod.rick_technology.mixin;

import cn.zzydd.mcmod.rick_technology.client.peek.PortalPeekClient;
import net.minecraft.client.Options;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = Options.class, remap = false)
abstract class PeekRenderDistanceMixin {
    @Inject(method = "m_193772_", at = @At("RETURN"), cancellable = true)
    private void rick$limitRemoteScene(CallbackInfoReturnable<Integer> callback) {
        // Both vanilla and Embeddium read this getter. Remote rendering and
        // resource setup keep the visible terrain within the received radius.
        if (PortalPeekClient.inView()) callback.setReturnValue(PortalPeekClient.renderDistance(callback.getReturnValueI()));
    }
}
