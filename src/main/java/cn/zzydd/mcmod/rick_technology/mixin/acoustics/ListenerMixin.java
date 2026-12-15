package cn.zzydd.mcmod.rick_technology.mixin.acoustics;

import cn.zzydd.mcmod.rick_technology.client.peek.PortalAcoustics;
import net.minecraft.client.Camera;
import net.minecraft.client.sounds.SoundManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = SoundManager.class, remap = false)
abstract class ListenerMixin {
    @Inject(method = "m_120361_", at = @At("HEAD"))
    private void rick$actualListener(Camera camera, CallbackInfo ci) {
        PortalAcoustics.listen(camera);
    }
}
