package cn.zzydd.mcmod.rick_technology.mixin;

import cn.zzydd.mcmod.rick_technology.client.peek.PortalPeekControls;
import cn.zzydd.mcmod.rick_technology.portal.PortalPeek;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = Player.class, remap = false)
public abstract class PeekPoseMixin {
    @Inject(method = "m_7594_()V", at = @At("HEAD"), cancellable = true)
    private void rickTechnology$observingPose(CallbackInfo ci) {
        var player = (Player)(Object)this;
        if (player instanceof ServerPlayer server ? PortalPeek.isObserving(server)
                : player.isLocalPlayer() && PortalPeekControls.observing()) {
            player.setPose(Pose.CROUCHING);
            ci.cancel();
        }
    }
}
