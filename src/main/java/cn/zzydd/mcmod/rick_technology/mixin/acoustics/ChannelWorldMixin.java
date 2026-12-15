package cn.zzydd.mcmod.rick_technology.mixin.acoustics;

import cn.zzydd.mcmod.rick_technology.client.peek.PortalAcoustics;
import com.mojang.blaze3d.audio.Channel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.sounds.ChannelAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.lang.ref.WeakReference;
import java.util.function.Consumer;

@Mixin(value = ChannelAccess.ChannelHandle.class, remap = false)
abstract class ChannelWorldMixin {
    @Unique private WeakReference<ClientLevel> rick$sourceWorld;

    @ModifyVariable(method = "m_120154_", at = @At("HEAD"), argsOnly = true)
    private Consumer<Channel> rick$bindSoundWorld(Consumer<Channel> action) {
        // SoundEngine.play configures a fresh handle on the client thread before the buffer or stream is ready.
        if (rick$sourceWorld == null) {
            Minecraft mc = Minecraft.getInstance();
            ClientLevel source = null;
            if (mc.isSameThread()) {
                source = PortalAcoustics.forwardedLevel;
                if (source == null) source = mc.level;
            }
            rick$sourceWorld = new WeakReference<>(source);
        }
        var origin = rick$sourceWorld;
        return channel -> {
            var scope = PortalAcoustics.CHANNEL_WORLD;
            var previous = scope.get();
            scope.set(origin);
            try { action.accept(channel); }
            finally {
                if (previous == null) scope.remove();
                else scope.set(previous);
            }
        };
    }
}
