package cn.zzydd.mcmod.rick_technology.mixin;

import cn.zzydd.mcmod.rick_technology.entity.PortalPeekHead;
import cn.zzydd.mcmod.rick_technology.portal.PortalPeek;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Explosion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

@Mixin(value = Explosion.class, remap = false)
abstract class PeekExplosionMixin {
    @Unique private Set<UUID> rickTechnology$hit;

    // Test the actual hit after vanilla filters blast range. A body merely inside the broad-phase box cannot absorb its head's hit.
    @Redirect(method = "m_46061_", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;m_6469_(Lnet/minecraft/world/damagesource/DamageSource;F)Z"))
    private boolean rickTechnology$hurtOnce(Entity entity, DamageSource source, float amount) {
        ServerPlayer owner = entity instanceof PortalPeekHead head ? head.liveOwner()
                : entity instanceof ServerPlayer player && (PortalPeek.isObserving(player)
                || rickTechnology$hit != null && rickTechnology$hit.contains(player.getUUID())) ? player : null;
        if (owner != null) {
            if (rickTechnology$hit == null) rickTechnology$hit = new HashSet<>();
            if (!rickTechnology$hit.add(owner.getUUID())) return false;
        }
        return entity.hurt(source, amount);
    }
}
