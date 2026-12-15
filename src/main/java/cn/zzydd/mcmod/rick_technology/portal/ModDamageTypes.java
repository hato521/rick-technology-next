package cn.zzydd.mcmod.rick_technology.portal;

import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.damagesource.DamageType;

public final class ModDamageTypes {
    public static final ResourceKey<DamageType> PORTAL_OVERLOAD = ResourceKey.create(
            Registries.DAMAGE_TYPE,
            RickPortalTechnology.id("portal_overload"));

    public static final ResourceKey<DamageType> PORTAL_SEVERANCE = ResourceKey.create(
            Registries.DAMAGE_TYPE,
            RickPortalTechnology.id("portal_severance"));

    public static final ResourceKey<DamageType> EMERGENCY_RETURN = ResourceKey.create(
            Registries.DAMAGE_TYPE,
            RickPortalTechnology.id("emergency_return"));

    private ModDamageTypes() {
    }
}
