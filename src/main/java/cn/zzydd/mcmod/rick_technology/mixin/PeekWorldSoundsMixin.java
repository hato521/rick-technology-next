package cn.zzydd.mcmod.rick_technology.mixin;

import cn.zzydd.mcmod.rick_technology.portal.peek.PortalPeekView;
import net.minecraft.network.protocol.Packet;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = PlayerList.class, remap = false)
abstract class PeekWorldSoundsMixin {
    @Shadow @Final private MinecraftServer f_11195_;

    @Inject(method = "m_11241_", at = @At("HEAD"))
    private void rick$copyWorldPacket(Player except, double x, double y, double z, double radius,
                                      ResourceKey<Level> dimension, Packet<?> packet, CallbackInfo callback) {
        PortalPeekView.forwardWorld(f_11195_, except, x, y, z, radius, dimension, packet);
    }
}
