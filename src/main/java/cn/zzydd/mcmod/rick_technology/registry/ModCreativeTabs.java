package cn.zzydd.mcmod.rick_technology.registry;

import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;

public final class ModCreativeTabs {
    public static final DeferredRegister<CreativeModeTab> CREATIVE_TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, RickPortalTechnology.MOD_ID);

    public static final RegistryObject<CreativeModeTab> MAIN = CREATIVE_TABS.register(
            "main",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.rick_technology.main"))
                    .icon(() -> ModItems.RICK_PORTAL_GUN.get().getDefaultInstance())
                    .displayItems((parameters, output) -> {
                        output.accept(ModItems.AETHER.get());
                        output.accept(ModItems.SUB_AETHER.get());
                        output.accept(ModItems.SUPER_AETHER.get());
                        output.accept(ModItems.RAW_AETHER.get());
                        output.accept(ModItems.RAW_SUB_AETHER.get());
                        output.accept(ModItems.RAW_SUPER_AETHER.get());
                        output.accept(ModItems.AETHER_CRYSTAL.get());
                        output.accept(ModItems.SUB_AETHER_CRYSTAL.get());
                        output.accept(ModItems.SUPER_AETHER_CRYSTAL.get());
                        output.accept(ModItems.AETHER_ORE.get());
                        output.accept(ModItems.SUB_AETHER_ORE.get());
                        output.accept(ModItems.SUPER_AETHER_ORE.get());
                        output.accept(ModItems.ENERGY_CONVERTER.get());
                        output.accept(ModItems.QUANTUM_LOCATOR_CHIP.get());
                        output.accept(ModItems.SPACE_STABILIZER.get());
                        output.accept(ModItems.PORTAL_CORE.get());
                        output.accept(ModItems.SUB_AETHER_EMITTER.get());
                        output.accept(ModItems.SUPER_AETHER_EMITTER.get());
                        output.accept(ModItems.BLUE_PORTAL_REAGENT.get());
                        output.accept(ModItems.GREEN_PORTAL_REAGENT.get());
                        output.accept(ModItems.YELLOW_PORTAL_REAGENT.get());
                        output.accept(ModItems.PROTOTYPE_PORTAL_GUN.get());
                        output.accept(ModItems.RICK_PORTAL_GUN.get());
                        output.accept(ModItems.EVIL_MORTY_PORTAL_GUN.get());
                        output.accept(ModItems.GUN_CABINET.get());
                        output.accept(ModItems.GUN_SHELL.get());
                        output.accept(cn.zzydd.mcmod.rick_technology.api.GunModels.shell(
                                cn.zzydd.mcmod.rick_technology.api.GunModels.GARAGE));
                        output.accept(ModItems.AETHER_CRYSTAL_GENERATOR.get());
                    })
                    .build()
    );

    private ModCreativeTabs() {
    }
}
