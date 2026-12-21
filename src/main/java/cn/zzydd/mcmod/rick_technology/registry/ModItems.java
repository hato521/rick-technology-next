package cn.zzydd.mcmod.rick_technology.registry;

import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import cn.zzydd.mcmod.rick_technology.item.PortalFluidItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.BlockItem;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

import java.util.function.Supplier;

public final class ModItems {
    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, RickPortalTechnology.MOD_ID);

    public static final RegistryObject<Item> AETHER = simpleItem("aether", Rarity.UNCOMMON);
    public static final RegistryObject<Item> SUB_AETHER = simpleItem("sub_aether", Rarity.RARE);
    public static final RegistryObject<Item> SUPER_AETHER = simpleItem("super_aether", Rarity.EPIC);
    public static final RegistryObject<Item> RAW_AETHER = simpleItem("raw_aether", Rarity.UNCOMMON);
    public static final RegistryObject<Item> RAW_SUB_AETHER = simpleItem("raw_sub_aether", Rarity.RARE);
    public static final RegistryObject<Item> RAW_SUPER_AETHER = simpleItem("raw_super_aether", Rarity.EPIC);
    public static final RegistryObject<Item> AETHER_CRYSTAL = simpleItem("aether_crystal", Rarity.UNCOMMON);
    public static final RegistryObject<Item> SUB_AETHER_CRYSTAL = simpleItem("sub_aether_crystal", Rarity.RARE);
    public static final RegistryObject<Item> SUPER_AETHER_CRYSTAL = simpleItem("super_aether_crystal", Rarity.EPIC);

    public static final RegistryObject<Item> GUN_SHELL = ITEMS.register("gun_shell",
            cn.zzydd.mcmod.rick_technology.item.GunShellItem::new);
    public static final RegistryObject<Item> WAYPOINT_NOTE = ITEMS.register("waypoint_note",
            cn.zzydd.mcmod.rick_technology.item.WaypointNoteItem::new);
    public static final RegistryObject<BlockItem> GUN_CABINET = ITEMS.register("gun_cabinet",
            () -> new cn.zzydd.mcmod.rick_technology.block.GunCabinetBlock.CabinetItem(ModBlocks.GUN_CABINET.get(),new Item.Properties()));
    public static final RegistryObject<BlockItem> AETHER_ORE = blockItem("aether_ore", ModBlocks.AETHER_ORE, new Item.Properties());
    public static final RegistryObject<BlockItem> SUB_AETHER_ORE = blockItem("sub_aether_ore", ModBlocks.SUB_AETHER_ORE, new Item.Properties());
    public static final RegistryObject<BlockItem> SUPER_AETHER_ORE = blockItem("super_aether_ore", ModBlocks.SUPER_AETHER_ORE,
            new Item.Properties().rarity(Rarity.EPIC));

    public static final RegistryObject<Item> ENERGY_CONVERTER = simpleItem("energy_converter", Rarity.UNCOMMON);
    public static final RegistryObject<Item> QUANTUM_LOCATOR_CHIP = simpleItem("quantum_locator_chip", Rarity.RARE);
    public static final RegistryObject<Item> SPACE_STABILIZER = simpleItem("space_stabilizer", Rarity.RARE);
    public static final RegistryObject<Item> PORTAL_CORE = simpleItem("portal_core", Rarity.RARE, 16);

    //【内部进度图标】仅供进度界面显示，不加入创造页签且不提供获取配方。
    public static final RegistryObject<Item> BLUE_PORTAL_ICON = ITEMS.register(
            "blue_portal_icon", () -> new Item(new Item.Properties()));
    public static final RegistryObject<Item> GREEN_PORTAL_ICON = ITEMS.register(
            "green_portal_icon", () -> new Item(new Item.Properties()));
    public static final RegistryObject<Item> YELLOW_PORTAL_ICON = ITEMS.register(
            "yellow_portal_icon", () -> new Item(new Item.Properties()));

    public static final RegistryObject<PortalFluidItem> BLUE_PORTAL_REAGENT = ITEMS.register(
            "blue_portal_reagent",
            () -> new PortalFluidItem(PortalGunTier.PROTOTYPE,
                    new Item.Properties().stacksTo(16).rarity(Rarity.UNCOMMON)));
    public static final RegistryObject<PortalFluidItem> GREEN_PORTAL_REAGENT = ITEMS.register(
            "green_portal_reagent",
            () -> new PortalFluidItem(PortalGunTier.RICK,
                    new Item.Properties().stacksTo(16).rarity(Rarity.RARE)));
    public static final RegistryObject<PortalFluidItem> YELLOW_PORTAL_REAGENT = ITEMS.register(
            "yellow_portal_reagent",
            () -> new PortalFluidItem(PortalGunTier.EVIL_MORTY,
                    new Item.Properties().stacksTo(16).rarity(Rarity.EPIC)));

    public static final RegistryObject<BlockItem> SUB_AETHER_EMITTER = blockItem("sub_aether_emitter",
            ModBlocks.SUB_AETHER_EMITTER, new Item.Properties().rarity(Rarity.EPIC));
    public static final RegistryObject<BlockItem> SUPER_AETHER_EMITTER = blockItem("super_aether_emitter",
            ModBlocks.SUPER_AETHER_EMITTER, new Item.Properties().rarity(Rarity.EPIC));
    public static final RegistryObject<BlockItem> AETHER_CRYSTAL_GENERATOR = blockItem("aether_crystal_generator",
            ModBlocks.AETHER_CRYSTAL_GENERATOR, new Item.Properties().rarity(Rarity.RARE));

    public static final RegistryObject<PortalGunItem> PROTOTYPE_PORTAL_GUN = ITEMS.register(
            "blue_portal_gun",
            () -> new PortalGunItem(PortalGunTier.PROTOTYPE,
                    new Item.Properties().stacksTo(1).rarity(Rarity.UNCOMMON)));
    public static final RegistryObject<PortalGunItem> RICK_PORTAL_GUN = ITEMS.register(
            "green_portal_gun",
            () -> new PortalGunItem(PortalGunTier.RICK,
                    new Item.Properties().stacksTo(1).rarity(Rarity.RARE)));
    public static final RegistryObject<PortalGunItem> EVIL_MORTY_PORTAL_GUN = ITEMS.register(
            "yellow_portal_gun",
            () -> new PortalGunItem(PortalGunTier.EVIL_MORTY,
                    new Item.Properties().stacksTo(1).rarity(Rarity.EPIC)));

    private static RegistryObject<Item> simpleItem(String name, Rarity rarity) {
        return ITEMS.register(name, () -> new Item(new Item.Properties().rarity(rarity)));
    }

    private static RegistryObject<Item> simpleItem(String name, Rarity rarity, int maxStackSize) {
        return ITEMS.register(name, () -> new Item(new Item.Properties().stacksTo(maxStackSize).rarity(rarity)));
    }

    private static RegistryObject<BlockItem> blockItem(String name, Supplier<? extends net.minecraft.world.level.block.Block> block,
                                                       Item.Properties properties) {
        return ITEMS.register(name, () -> new BlockItem(block.get(), properties));
    }

    private ModItems() {
    }
}
