package cn.zzydd.mcmod.rick_technology.registry;

import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import cn.zzydd.mcmod.rick_technology.entity.PortalPeekHead;
import cn.zzydd.mcmod.rick_technology.portal.PortalEntity;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;

public final class ModEntities {
    public static final DeferredRegister<EntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.ENTITY_TYPE, RickPortalTechnology.MOD_ID);

    public static final RegistryObject<EntityType<PortalEntity>> PORTAL =
            ENTITIES.register("portal", () -> EntityType.Builder.<PortalEntity>of(PortalEntity::new, MobCategory.MISC)
                    .sized(3.3F, 3.3F).fireImmune()
                    .clientTrackingRange(12)
                    .updateInterval(1)
                    .build(RickPortalTechnology.MOD_ID + ":portal"));

    public static final RegistryObject<EntityType<PortalPeekHead>> PEEK_HEAD =
            ENTITIES.register("peek_head", () -> EntityType.Builder.<PortalPeekHead>of(PortalPeekHead::new, MobCategory.MISC)
                    .sized(0.5F, 0.5F).noSave().noSummon().clientTrackingRange(10).updateInterval(1)
                    .build(RickPortalTechnology.MOD_ID + ":peek_head"));

    private ModEntities() {
    }
}
