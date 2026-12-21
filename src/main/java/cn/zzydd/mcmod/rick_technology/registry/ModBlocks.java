package cn.zzydd.mcmod.rick_technology.registry;

import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import cn.zzydd.mcmod.rick_technology.block.SubAetherEmitterBlock;
import cn.zzydd.mcmod.rick_technology.block.GunCabinetBlock;
import cn.zzydd.mcmod.rick_technology.block.AetherCrystalGeneratorBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class ModBlocks {
    public static final DeferredRegister<Block> BLOCKS =
            DeferredRegister.create(ForgeRegistries.BLOCKS, RickPortalTechnology.MOD_ID);

    public static final RegistryObject<GunCabinetBlock> GUN_CABINET = BLOCKS.register("gun_cabinet",
            () -> new GunCabinetBlock(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_CYAN)
                    .strength(2.5f,6f).sound(SoundType.METAL).noOcclusion().lightLevel(state -> 5)
                    .pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK)));

    public static final RegistryObject<SubAetherEmitterBlock> SUB_AETHER_EMITTER = BLOCKS.register(
            "sub_aether_emitter",
            () -> new SubAetherEmitterBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_PURPLE)
                    .strength(5.0F, 1200.0F)
                    .requiresCorrectToolForDrops()
                    .sound(SoundType.METAL)
                    .lightLevel(state -> 5))
    );

    public static final RegistryObject<SubAetherEmitterBlock> SUPER_AETHER_EMITTER = BLOCKS.register(
            "super_aether_emitter",
            () -> new SubAetherEmitterBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_MAGENTA)
                    .strength(6.0F, 1200.0F)
                    .requiresCorrectToolForDrops()
                    .sound(SoundType.METAL)
                    .lightLevel(state -> 8))
    );

    public static final RegistryObject<AetherCrystalGeneratorBlock> AETHER_CRYSTAL_GENERATOR = BLOCKS.register(
            "aether_crystal_generator",
            () -> new AetherCrystalGeneratorBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_CYAN)
                    .strength(5.0F, 1200.0F)
                    .requiresCorrectToolForDrops()
                    .sound(SoundType.METAL)
                    .lightLevel(state -> 4))
    );

    public static final RegistryObject<Block> AETHER_ORE = ore("aether_ore", MapColor.COLOR_GRAY, 40.0F);
    public static final RegistryObject<Block> SUB_AETHER_ORE = ore("sub_aether_ore", MapColor.COLOR_GRAY, 50.0F);
    public static final RegistryObject<Block> SUPER_AETHER_ORE = ore("super_aether_ore", MapColor.COLOR_GRAY, 80.0F);

    private static RegistryObject<Block> ore(String name, MapColor color, float destroyTime) {
        return BLOCKS.register(name, () -> new Block(BlockBehaviour.Properties.of()
                .mapColor(color)
                .strength(destroyTime, 1200.0F)
                .requiresCorrectToolForDrops()
                .sound(SoundType.DEEPSLATE)));
    }

    private ModBlocks() {
    }
}
