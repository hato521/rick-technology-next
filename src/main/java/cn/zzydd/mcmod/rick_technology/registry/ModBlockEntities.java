package cn.zzydd.mcmod.rick_technology.registry;

import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import cn.zzydd.mcmod.rick_technology.block.entity.SubAetherEmitterBlockEntity;
import cn.zzydd.mcmod.rick_technology.block.entity.GunCabinetEntity;
import cn.zzydd.mcmod.rick_technology.block.entity.AetherCrystalGeneratorBlockEntity;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;

public final class ModBlockEntities {
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, RickPortalTechnology.MOD_ID);

    public static final RegistryObject<BlockEntityType<GunCabinetEntity>> GUN_CABINET =
            BLOCK_ENTITIES.register("gun_cabinet", () -> BlockEntityType.Builder.of(
                    GunCabinetEntity::new, ModBlocks.GUN_CABINET.get()).build(null));

    public static final RegistryObject<BlockEntityType<SubAetherEmitterBlockEntity>> SUB_AETHER_EMITTER =
            BLOCK_ENTITIES.register("sub_aether_emitter", () -> BlockEntityType.Builder.of(
                    SubAetherEmitterBlockEntity::new,
                    ModBlocks.SUB_AETHER_EMITTER.get(), ModBlocks.SUPER_AETHER_EMITTER.get()).build(null));

    public static final RegistryObject<BlockEntityType<AetherCrystalGeneratorBlockEntity>> AETHER_CRYSTAL_GENERATOR =
            BLOCK_ENTITIES.register("aether_crystal_generator", () -> BlockEntityType.Builder.of(
                    AetherCrystalGeneratorBlockEntity::new, ModBlocks.AETHER_CRYSTAL_GENERATOR.get()).build(null));

    private ModBlockEntities() {
    }
}
