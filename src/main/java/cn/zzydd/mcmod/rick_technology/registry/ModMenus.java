package cn.zzydd.mcmod.rick_technology.registry;

import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import cn.zzydd.mcmod.rick_technology.menu.PortalGunMenu;
import cn.zzydd.mcmod.rick_technology.menu.GunCabinetMenu;
import cn.zzydd.mcmod.rick_technology.menu.CabinetStorageMenu;
import cn.zzydd.mcmod.rick_technology.menu.SubAetherEmitterMenu;
import cn.zzydd.mcmod.rick_technology.menu.AetherCrystalGeneratorMenu;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.inventory.MenuType;
import net.minecraftforge.common.extensions.IForgeMenuType;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;

public final class ModMenus {
    public static final DeferredRegister<MenuType<?>> MENUS =
            DeferredRegister.create(Registries.MENU, RickPortalTechnology.MOD_ID);

    public static final RegistryObject<MenuType<CabinetStorageMenu>> CABINET_STORAGE =
            MENUS.register("cabinet_storage", () -> IForgeMenuType.create(CabinetStorageMenu::new));
    public static final RegistryObject<MenuType<GunCabinetMenu>> GUN_CABINET =
            MENUS.register("gun_cabinet", () -> IForgeMenuType.create(GunCabinetMenu::new));
    public static final RegistryObject<MenuType<PortalGunMenu>> PORTAL_GUN =
            MENUS.register("portal_gun", () -> IForgeMenuType.create(PortalGunMenu::new));
    public static final RegistryObject<MenuType<SubAetherEmitterMenu>> SUB_AETHER_EMITTER =
            MENUS.register("sub_aether_emitter", () -> IForgeMenuType.create(SubAetherEmitterMenu::new));
    public static final RegistryObject<MenuType<AetherCrystalGeneratorMenu>> AETHER_CRYSTAL_GENERATOR =
            MENUS.register("aether_crystal_generator", () -> IForgeMenuType.create(AetherCrystalGeneratorMenu::new));

    private ModMenus() {
    }
}
