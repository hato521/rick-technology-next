package cn.zzydd.mcmod.rick_technology.mixin;

import cn.zzydd.mcmod.rick_technology.client.peek.PortalPeekClient;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.sounds.SoundManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = Minecraft.class, remap = false)
abstract class PeekSoundListenerMixin {
    @Redirect(method = "m_91383_", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/sounds/SoundManager;m_120361_(Lnet/minecraft/client/Camera;)V"))
    private void rick$listenAtExit(SoundManager sounds, Camera source) {
        sounds.updateSource(PortalPeekClient.soundCamera(source));
    }
}
