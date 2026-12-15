package cn.zzydd.mcmod.rick_technology.mixin;

import cn.zzydd.mcmod.rick_technology.entity.PortalPeekHeads;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.fluids.FluidType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import java.util.function.BiPredicate;

/** Vanilla runs its extinguishing test both after movement and in a stationary living tick. */
@Mixin(value = LivingEntity.class, remap = false)
abstract class PeekLivingEnvironmentMixin {
    @Redirect(method = "m_6075_", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;m_20071_()Z"))
    private boolean rickTechnology$wetWhileStill(LivingEntity body) { return PortalPeekHeads.wetForFire(body); }

    @Redirect(method = "m_6075_", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;isInFluidType(Ljava/util/function/BiPredicate;)Z"),
            require = 0, expect = 1, allow = 1)
    private boolean rickTechnology$extinguishWhileStill(LivingEntity body, BiPredicate<FluidType,Double> test) {
        return PortalPeekHeads.extinguishingFluid(body, test);
    }
}
