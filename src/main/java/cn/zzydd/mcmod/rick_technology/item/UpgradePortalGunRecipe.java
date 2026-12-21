package cn.zzydd.mcmod.rick_technology.item;

import cn.zzydd.mcmod.rick_technology.api.GunModels;
import cn.zzydd.mcmod.rick_technology.registry.ModItems;
import cn.zzydd.mcmod.rick_technology.registry.ModRegistries;
import com.google.gson.JsonObject;
import net.minecraft.core.NonNullList;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.ShapedRecipe;

/** 只改变绿升黄时原格的合成余物。原配方书、镜像摆法和材料均沿用有序配方。 */
public final class UpgradePortalGunRecipe extends ShapedRecipe {
    private UpgradePortalGunRecipe(ShapedRecipe recipe) {
        super(recipe.getId(),recipe.getGroup(),recipe.category(),recipe.getWidth(),recipe.getHeight(),
                recipe.getIngredients(),recipe.getResultItem(RegistryAccess.EMPTY),recipe.showNotification());
    }

    @Override public NonNullList<ItemStack> getRemainingItems(CraftingContainer grid) {
        var left=super.getRemainingItems(grid);
        if(getResultItem(RegistryAccess.EMPTY).is(ModItems.EVIL_MORTY_PORTAL_GUN.get())){
            for(int i=0;i<grid.getContainerSize();i++){
                var input=grid.getItem(i);
                if(input.is(ModItems.RICK_PORTAL_GUN.get()) && GunModels.hasSelection(input)){
                    // 提供者暂时不在也要交还原始 ID，不把缺失款洗成经典款或复制枪的任何其他状态。
                    String id=GunModels.storedId(input);
                    if(!id.isEmpty() && !id.equals(GunModels.CLASSIC.toString())){
                        var shell=new ItemStack(ModItems.GUN_SHELL.get());
                        shell.getOrCreateTag().putString(GunModels.MODEL_TAG,id);
                        left.set(i,shell);
                    }
                }
            }
        }
        return left;
    }

    @Override public RecipeSerializer<?> getSerializer(){return ModRegistries.UPGRADE_GUN.get();}

    public static final class Serializer implements RecipeSerializer<UpgradePortalGunRecipe> {
        @Override public UpgradePortalGunRecipe fromJson(ResourceLocation id,JsonObject data) {
            return new UpgradePortalGunRecipe(SHAPED_RECIPE.fromJson(id,data));
        }
        @Override public UpgradePortalGunRecipe fromNetwork(ResourceLocation id,FriendlyByteBuf buf) {
            return new UpgradePortalGunRecipe(SHAPED_RECIPE.fromNetwork(id,buf));
        }
        @Override public void toNetwork(FriendlyByteBuf buf,UpgradePortalGunRecipe recipe){
            SHAPED_RECIPE.toNetwork(buf,recipe);
        }
    }
}
