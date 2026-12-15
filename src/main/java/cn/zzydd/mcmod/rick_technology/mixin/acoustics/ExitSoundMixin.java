package cn.zzydd.mcmod.rick_technology.mixin.acoustics;

import cn.zzydd.mcmod.rick_technology.client.peek.PortalAcoustics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "cn.zzydd.mcmod.rick_technology.client.peek.PortalPeekClient$View", remap = false)
abstract class ExitSoundMixin {
    @Shadow @Final private ClientLevel level;

    @Inject(method = "close", at = @At("HEAD"))
    private void rick$releaseExitListener(CallbackInfo ci) {
        // The detached view closes without calling Minecraft.setLevel, including during disconnect.
        PortalAcoustics.unload(level);
    }

    @Redirect(method = "dispatch", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/sounds/SoundManager;m_120367_(Lnet/minecraft/client/resources/sounds/SoundInstance;)V"))
    private void rick$bindExitSound(SoundManager manager, SoundInstance sound) {
        var previous = PortalAcoustics.forwardedLevel;
        PortalAcoustics.forwardedLevel = level;
        try { manager.play(sound); }
        finally { PortalAcoustics.forwardedLevel = previous; }
    }
}
