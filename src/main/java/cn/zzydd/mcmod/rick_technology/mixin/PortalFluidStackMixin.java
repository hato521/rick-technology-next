package cn.zzydd.mcmod.rick_technology.mixin;

import cn.zzydd.mcmod.rick_technology.api.PortalFluidBilling;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Write the live balance on durable serialization or a physical stack split. Vanilla tracking
 * copies remain cheap and never acquire a gun's live billing session. */
@Mixin(value = ItemStack.class, remap = false)
public abstract class PortalFluidStackMixin {
    @Inject(method = "m_41739_(Lnet/minecraft/nbt/CompoundTag;)Lnet/minecraft/nbt/CompoundTag;",
            at = @At("HEAD"), cancellable = true, remap = false)
    private void rickTechnology$saveFluid(CompoundTag tag, CallbackInfoReturnable<CompoundTag> result) {
        var gun = (ItemStack) (Object) this;
        var snapshot = PortalFluidBilling.forSave(gun, gun);
        if (snapshot != gun) result.setReturnValue(snapshot.save(tag));
    }

    @Inject(method = "m_41620_(I)Lnet/minecraft/world/item/ItemStack;", at = @At("HEAD"), remap = false)
    private void rickTechnology$transferFluid(int count, CallbackInfoReturnable<ItemStack> result) {
        if (count > 0) PortalFluidBilling.checkpoint((ItemStack) (Object) this);
    }
}
