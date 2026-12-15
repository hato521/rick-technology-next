package cn.zzydd.mcmod.rick_technology.mixin;

import cn.zzydd.mcmod.rick_technology.client.peek.PortalPeekControls;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(value = Entity.class, remap = false)
public abstract class PeekPredictMovementMixin {
    // Slot 3 is the collision-resolved step, separate from the requested movement argument.
    @ModifyVariable(method = "m_6478_(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V",
            at = @At("STORE"), index = 3, require = 1, allow = 1)
    private Vec3 rickTechnology$peekAtContact(Vec3 movement, MoverType mover, Vec3 requested) {
        var entity = (Entity)(Object)this;
        return entity instanceof LocalPlayer local ? PortalPeekControls.movement(local, mover, movement) : movement;
    }
}
