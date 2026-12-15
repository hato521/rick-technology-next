package cn.zzydd.mcmod.rick_technology.portal;

import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

import javax.annotation.Nullable;

public final class PortalSeveranceDamageSource extends DamageSource {
    public PortalSeveranceDamageSource(Holder<DamageType> type, @Nullable Entity closer) {
        super(type, closer);
    }

    @Override
    public Component getLocalizedDeathMessage(LivingEntity victim) {
        Entity closer = getEntity();
        if (closer != null) {
            return Component.translatable("death.attack.portal_severance.player",
                    victim.getDisplayName(), closer.getDisplayName());
        }
        return Component.translatable("death.attack.portal_severance", victim.getDisplayName());
    }
}
