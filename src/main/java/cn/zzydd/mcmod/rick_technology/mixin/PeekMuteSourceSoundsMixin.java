package cn.zzydd.mcmod.rick_technology.mixin;

import cn.zzydd.mcmod.rick_technology.client.peek.PortalPeekClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ClientPacketListener.class, remap = false)
abstract class PeekMuteSourceSoundsMixin {
    @Inject(method = {"m_5863_", "m_8068_"}, at = @At("HEAD"), cancellable = true, require = 2)
    private void rick$ignoreEntryPackets(CallbackInfo callback) {
        if (Minecraft.getInstance().isSameThread() && PortalPeekClient.showing() && !PortalPeekClient.showingLocalView()
                && !PortalPeekClient.inView()) callback.cancel();
    }
}
