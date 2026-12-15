package cn.zzydd.mcmod.rick_technology.mixin;

import cn.zzydd.mcmod.rick_technology.client.peek.PortalPeekClient;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = PlayerRenderer.class, remap = false)
abstract class PeekPlayerModelMixin {
    @Inject(method = "m_117818_", at = @At("TAIL"))
    private void rick$hideObservedHead(AbstractClientPlayer player, CallbackInfo callback) {
        if (!PortalPeekClient.headHidden(player.getUUID())) return;
        PlayerModel<AbstractClientPlayer> model = ((PlayerRenderer)(Object)this).getModel();
        model.head.visible = false;
        model.hat.visible = false;
    }
}
