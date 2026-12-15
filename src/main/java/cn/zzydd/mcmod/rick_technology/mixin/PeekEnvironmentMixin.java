package cn.zzydd.mcmod.rick_technology.mixin;

import cn.zzydd.mcmod.rick_technology.entity.PortalPeekHeads;
import net.minecraft.world.entity.Entity;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.material.Fluid;
import net.minecraftforge.fluids.FluidType;
import java.util.function.BiPredicate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Read fluid at the exposed eyes for environmental effects. Keep physical movement and source-side fire blocks local. */
@Mixin(value = Entity.class, remap = false)
abstract class PeekEnvironmentMixin {
    @Redirect(method = "m_6075_", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;m_20077_()Z"), require = 2)
    private boolean rickTechnology$lavaAtHead(Entity body) { return PortalPeekHeads.lavaContact(body); }

    @Inject(method = "m_204029_", at = @At("HEAD"), cancellable = true)
    private void rickTechnology$eyeContact(TagKey<Fluid> tag, CallbackInfoReturnable<Boolean> result) {
        var session = PortalPeekHeads.exposed((Entity)(Object)this);
        if (session != null) result.setReturnValue(PortalPeekHeads.eyeFluid(session).is(tag));
    }

    @Redirect(method = "m_6478_", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;m_20071_()Z"), require = 2)
    private boolean rickTechnology$wetOnMovement(Entity body) { return PortalPeekHeads.wetForFire(body); }

    // Forge adds two extinguishing predicates alongside the vanilla water tests. They are absent
    // from the vanilla-derived compatibility fixture, which still exercises the two redirects above.
    @Redirect(method = "m_6478_", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;isInFluidType(Ljava/util/function/BiPredicate;)Z"),
            require = 0, expect = 2, allow = 2)
    private boolean rickTechnology$extinguishOnMovement(Entity body, BiPredicate<FluidType,Double> test) {
        return PortalPeekHeads.extinguishingFluid(body, test);
    }

    // The fluid-pushing pass clears fire before LivingEntity's stationary test. Keep the
    // actual water push at the feet, but let the current exit eyes decide this side effect.
    @Redirect(method = {"m_20073_", "m_20074_"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;m_20095_()V"), require = 1, allow = 2)
    private void rickTechnology$fluidExtinguishesAtHead(Entity body) {
        var session = PortalPeekHeads.exposed(body);
        if (session == null || PortalPeekHeads.eyeFluid(session).getType().getFluidType().canExtinguish(body)) {
            body.clearFire();
        }
    }
}
