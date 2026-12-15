package cn.zzydd.mcmod.rick_technology.mixin;

import cn.zzydd.mcmod.rick_technology.entity.PortalPeekHead;
import cn.zzydd.mcmod.rick_technology.entity.PortalPeekHeads;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.ai.goal.target.TargetGoal;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keep the mob's own player-target goal, activation interval, priorities, line of sight and attack behavior. */
@Mixin(value = NearestAttackableTargetGoal.class, remap = false)
abstract class PeekTargetGoalMixin extends TargetGoal {
    @Shadow @Final protected Class<?> f_26048_;
    @Shadow protected LivingEntity f_26050_;
    @Shadow protected TargetingConditions f_26051_;
    protected PeekTargetGoalMixin(Mob mob, boolean see) { super(mob, see); }

    @Inject(method = "m_26073_", at = @At("RETURN"))
    private void rickTechnology$considerHeads(CallbackInfo ci) {
        if (!PortalPeekHeads.any() || !Player.class.isAssignableFrom(f_26048_)) return;
        double range = getFollowDistance();
        var candidates = mob.level().getEntitiesOfClass(PortalPeekHead.class, mob.getBoundingBox().inflate(range));
        if (candidates.isEmpty()) return;
        var playerFilter = ((PeekTargetConditions)(Object)f_26051_).rickTechnology$selector();
        // A mod's Player-only predicate must receive the actual player. Native distance and visibility use the exposed head.
        var local = f_26051_.copy().selector(null);
        double best = f_26050_ == null ? Double.POSITIVE_INFINITY : mob.distanceToSqr(f_26050_);
        for (PortalPeekHead head : candidates) {
            var owner = head.liveOwner();
            double distance = mob.distanceToSqr(head);
            if (distance >= best || owner == null || !f_26048_.isInstance(owner) || !mob.canAttack(owner)
                    || mob.isAlliedTo(owner) || playerFilter != null && !playerFilter.test(owner) || !local.test(mob, head)) continue;
            f_26050_ = head;
            best = distance;
        }
    }
}
