package cn.zzydd.mcmod.rick_technology.mixin;

import cn.zzydd.mcmod.rick_technology.client.peek.PortalPeekClient;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = HumanoidArmorLayer.class, remap = false)
abstract class PeekPlayerArmorLayerMixin {
    @Inject(method = "m_117118_", at = @At("HEAD"), cancellable = true)
    private void rick$moveHelmet(PoseStack pose, MultiBufferSource buffer, LivingEntity actor, EquipmentSlot slot,
                                 int light, HumanoidModel<?> armor, CallbackInfo callback) {
        if (slot == EquipmentSlot.HEAD && actor instanceof Player && PortalPeekClient.headHidden(actor.getUUID())) {
            callback.cancel();
        }
    }
}
