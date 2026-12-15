package cn.zzydd.mcmod.rick_technology.item;

import cn.zzydd.mcmod.rick_technology.Diagnostics;
import cn.zzydd.mcmod.rick_technology.registry.ModRegistries;
import net.minecraft.core.NonNullList;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CustomRecipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.ForgeHooks;

public final class MergePortalFluidRecipe extends CustomRecipe {
    public MergePortalFluidRecipe(ResourceLocation id, CraftingBookCategory category) {
        super(id, category);
    }

    @Override
    public boolean canCraftInDimensions(int width, int height) {
        return width >= 2 && height >= 2;
    }

    private record Merge(PortalFluidItem fluid, ItemStack receiver, ItemStack donor,
                         int resultUses, int remainingUses, int returnSlot) {}

    private Merge merge(CraftingContainer grid) {
        if (!canCraftInDimensions(grid.getWidth(), grid.getHeight())) return null;
        int first = -1, second = -1, empty = -1;
        for (int slot = 0; slot < grid.getContainerSize(); slot++) {
            ItemStack stack = grid.getItem(slot);
            if (stack.isEmpty()) {
                if (empty < 0) empty = slot;
                continue;
            }
            if (first < 0) first = slot;
            else if (second < 0) second = slot;
            else return null;
        }
        if (second < 0) return null;
        ItemStack receiver = grid.getItem(first);
        ItemStack donor = grid.getItem(second);
        if (!(receiver.getItem() instanceof PortalFluidItem fluid) || !donor.is(fluid)) return null;
        int capacity = fluid.capacity();
        int receiverUses = fluid.contents(receiver);
        int donorUses = fluid.contents(donor);
        if (receiverUses <= 0 || donorUses <= 0 || receiverUses >= capacity || donorUses >= capacity) return null;
        int moved = Math.min(capacity - receiverUses, donorUses);
        // Vanilla consumes one per occupied slot. Return the donor where it fits even if both inputs are stacks.
        int returnSlot = second;
        if (donor.getCount() > 1) returnSlot = receiver.getCount() == 1 ? first : empty;
        return new Merge(fluid, receiver, donor, receiverUses + moved, donorUses - moved, returnSlot);
    }

    @Override
    public boolean matches(CraftingContainer grid, Level level) {
        return merge(grid) != null;
    }

    @Override
    public ItemStack assemble(CraftingContainer grid, RegistryAccess registries) {
        Merge merge = merge(grid);
        if (merge == null) return ItemStack.EMPTY;
        ItemStack result = merge.receiver.copyWithCount(1);
        merge.fluid.fillBottle(result, merge.resultUses);
        return result;
    }

    @Override
    public NonNullList<ItemStack> getRemainingItems(CraftingContainer grid) {
        NonNullList<ItemStack> items = NonNullList.withSize(grid.getContainerSize(), ItemStack.EMPTY);
        Merge merge = merge(grid);
        if (merge == null) return items;
        ItemStack remainder = new ItemStack(Items.GLASS_BOTTLE);
        if (merge.remainingUses > 0) {
            remainder = merge.donor.copyWithCount(1);
            merge.fluid.fillBottle(remainder, merge.remainingUses);
        }
        items.set(merge.returnSlot, remainder);
        if (Diagnostics.isDetailed() && ForgeHooks.getCraftingPlayer() instanceof ServerPlayer) {
            Diagnostics.debug("FLUID_BOTTLES_MERGED item={} result={} remaining={} slot={}",
                    merge.fluid, merge.resultUses, merge.remainingUses, merge.returnSlot);
        }
        return items;
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return ModRegistries.MERGE_PORTAL_FLUID.get();
    }
}
