package cn.zzydd.mcmod.rick_technology.mixin;

import cn.zzydd.mcmod.rick_technology.client.peek.PortalPeekControls;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ClientPacketListener.class, remap = false)
public abstract class PeekClientImpulseMixin {
    @Inject(method = "m_8048_(Lnet/minecraft/network/protocol/game/ClientboundSetEntityMotionPacket;)V", at = @At("TAIL"))
    private void rickTechnology$bodyMotion(ClientboundSetEntityMotionPacket packet, CallbackInfo ci) {
        var body = Minecraft.getInstance().player;
        if (body != null && body.getId() == packet.getId())
            PortalPeekControls.impulse(body, body.getDeltaMovement());
    }

    @Inject(method = "m_7345_(Lnet/minecraft/network/protocol/game/ClientboundExplodePacket;)V", at = @At("TAIL"))
    private void rickTechnology$bodyExplosion(ClientboundExplodePacket packet, CallbackInfo ci) {
        var body = Minecraft.getInstance().player;
        if (body != null) PortalPeekControls.impulse(body,
                new Vec3(packet.getKnockbackX(), packet.getKnockbackY(), packet.getKnockbackZ()));
    }
}
