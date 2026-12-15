package cn.zzydd.mcmod.rick_technology.mixin;

import cn.zzydd.mcmod.rick_technology.portal.peek.PortalPeekView;
import net.minecraft.network.protocol.Packet;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.server.level.ChunkMap$TrackedEntity", remap = false)
abstract class PeekEntityUpdatesMixin {
    @Shadow @Final private Entity f_140472_;

    @Inject(method = "m_140489_", at = @At("HEAD"))
    private void rick$copyPacket(Packet<?> packet, CallbackInfo callback) {
        PortalPeekView.forwardEntity(f_140472_, packet);
    }
}
