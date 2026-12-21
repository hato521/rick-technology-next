package cn.zzydd.mcmod.rick_technology.registry;

import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import cn.zzydd.mcmod.rick_technology.item.MergePortalFluidRecipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.SimpleCraftingRecipeSerializer;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class ModRegistries {
    private static final DeferredRegister<RecipeSerializer<?>> RECIPES =
            DeferredRegister.create(ForgeRegistries.RECIPE_SERIALIZERS, RickPortalTechnology.MOD_ID);
    public static final RegistryObject<SimpleCraftingRecipeSerializer<MergePortalFluidRecipe>> MERGE_PORTAL_FLUID =
            RECIPES.register("merge_portal_fluid", () -> new SimpleCraftingRecipeSerializer<>(MergePortalFluidRecipe::new));

    public static final RegistryObject<cn.zzydd.mcmod.rick_technology.item.UpgradePortalGunRecipe.Serializer> UPGRADE_GUN =
            RECIPES.register("upgrade_portal_gun",cn.zzydd.mcmod.rick_technology.item.UpgradePortalGunRecipe.Serializer::new);

    private ModRegistries() {
    }

    public static void register(IEventBus modBus) {
        ModBlocks.BLOCKS.register(modBus);
        ModEntities.ENTITIES.register(modBus);
        ModBlockEntities.BLOCK_ENTITIES.register(modBus);
        ModItems.ITEMS.register(modBus);
        RECIPES.register(modBus);
        ModMenus.MENUS.register(modBus);
        ModSoundEvents.SOUND_EVENTS.register(modBus);
        ModCreativeTabs.CREATIVE_TABS.register(modBus);
    }
}
