package cn.zzydd.mcmod.rick_technology.mixin;

import cn.zzydd.mcmod.rick_technology.portal.PortalWallCollision;
import cn.zzydd.mcmod.rick_technology.portal.PortalPeek;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(value = Entity.class, remap = false)
public abstract class PortalCollisionMixin {
    // Forge 1.20.1 Entity.collide stores Level.getEntityCollisions once and reuses the list for
    // both ordinary motion and step-up. Preserve all vanilla collision boxes in that same list.
    @ModifyVariable(method = "m_20272_(Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/Vec3;",
            at = @At("STORE"), ordinal = 0, require = 1, allow = 1, remap = false)
    private List<VoxelShape> rickTechnology$portalWalls(List<VoxelShape> vanilla, Vec3 movement) {
        return PortalWallCollision.withPortalWalls(vanilla, (Entity)(Object)this, movement);
    }

    @Inject(method = "m_6478_(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V", at = @At("TAIL"))
    private void rickTechnology$acceptedExternalMotion(MoverType mover, Vec3 movement, CallbackInfo ci) {
        // The connection restores the player's pre-doTick position after SELF travel (including
        // gravity). Commit walking and jumping only at the validated movement packet. External
        // movers such as pistons still own their collision-resolved displacement here.
        if (mover != MoverType.SELF && mover != MoverType.PLAYER && (Object)this instanceof ServerPlayer player)
            PortalPeek.externalMovement(player, mover == MoverType.PISTON || mover == MoverType.SHULKER);
    }

    @Inject(method = "m_5997_(DDD)V", at = @At("HEAD"))
    private void rickTechnology$peekPush(double x, double y, double z, CallbackInfo ci) {
        if ((Object)this instanceof ServerPlayer player && PortalPeek.isObserving(player))
            PortalPeek.force(player, new Vec3(x, y, z));
    }
}
