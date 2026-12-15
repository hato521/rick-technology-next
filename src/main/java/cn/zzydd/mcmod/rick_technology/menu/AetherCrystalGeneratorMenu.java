package cn.zzydd.mcmod.rick_technology.menu;

import cn.zzydd.mcmod.rick_technology.block.entity.AetherCrystalGeneratorBlockEntity;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem;
import cn.zzydd.mcmod.rick_technology.registry.ModMenus;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.ItemStackHandler;
import net.minecraftforge.items.SlotItemHandler;

import java.util.function.IntSupplier;

public final class AetherCrystalGeneratorMenu extends AbstractContainerMenu {
    private static final int MACHINE_SLOTS = 2;
    private BlockPos pos;
    private final SplitIntData energyData;
    private final SplitIntData burnRemainingData;
    private final SplitIntData burnTotalData;
    private final DataSlot activeData;

    public AetherCrystalGeneratorMenu(int id, Inventory inventory, FriendlyByteBuf buffer) {
        // Forge 1.20.1 menus get an empty buffer; the position arrives via MenuOpenDataPayload.
        this(id, inventory, BlockPos.ZERO, null);
    }

    public void setClientPos(BlockPos pos) {
        this.pos = pos;
    }

    public AetherCrystalGeneratorMenu(int id, Inventory inventory, AetherCrystalGeneratorBlockEntity generator) {
        this(id, inventory, generator.getBlockPos(), generator);
    }

    private AetherCrystalGeneratorMenu(
            int id, Inventory inventory, BlockPos pos, AetherCrystalGeneratorBlockEntity generator
    ) {
        super(ModMenus.AETHER_CRYSTAL_GENERATOR.get(), id);
        this.pos = pos;
        ItemStackHandler handler = generator == null ? clientHandler() : generator.items();
        addSlot(new SlotItemHandler(handler, AetherCrystalGeneratorBlockEntity.FUEL_SLOT, 44, 49));
        addSlot(new SlotItemHandler(handler, AetherCrystalGeneratorBlockEntity.CHARGE_SLOT, 224, 49));

        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                addSlot(new Slot(inventory, column + row * 9 + 9, 49 + column * 18, 109 + row * 18));
            }
        }
        for (int column = 0; column < 9; column++) {
            addSlot(new Slot(inventory, column, 49 + column * 18, 167));
        }

        energyData = splitData(generator, generator == null ? null : generator::getEnergyStored);
        burnRemainingData = splitData(generator, generator == null ? null : generator::burnTimeRemaining);
        burnTotalData = splitData(generator, generator == null ? null : generator::burnTimeTotal);
        addDataSlot(energyData.lowSlot());
        addDataSlot(energyData.highSlot());
        addDataSlot(burnRemainingData.lowSlot());
        addDataSlot(burnRemainingData.highSlot());
        addDataSlot(burnTotalData.lowSlot());
        addDataSlot(burnTotalData.highSlot());
        activeData = addDataSlot(activeData(generator));
    }

    private static SplitIntData splitData(AetherCrystalGeneratorBlockEntity generator,
                                          IntSupplier value) {
        return generator == null ? SplitIntData.client(0) : SplitIntData.server(value);
    }

    private static ItemStackHandler clientHandler() {
        return new ItemStackHandler(2) {
            @Override public boolean isItemValid(int slot, ItemStack stack) {
                return slot == AetherCrystalGeneratorBlockEntity.FUEL_SLOT
                        ? AetherCrystalGeneratorBlockEntity.fuelTicks(stack) > 0
                        : stack.getItem() instanceof PortalGunItem;
            }
            @Override public int getSlotLimit(int slot) {
                return slot == AetherCrystalGeneratorBlockEntity.CHARGE_SLOT ? 1 : super.getSlotLimit(slot);
            }
        };
    }

    private static DataSlot activeData(AetherCrystalGeneratorBlockEntity generator) {
        if (generator == null) return DataSlot.standalone();
        return new DataSlot() {
            @Override public int get() {
                return generator.active() ? 1 : 0;
            }
            @Override public void set(int value) { }
        };
    }

    public int energy() { return energyData.get(); }
    public int burnRemaining() { return burnRemainingData.get(); }
    public int burnTotal() { return burnTotalData.get(); }
    public boolean active() { return activeData.get() != 0; }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        ItemStack current = slot.getItem();
        ItemStack original = current.copy();
        if (index < MACHINE_SLOTS) {
            if (!moveItemStackTo(current, MACHINE_SLOTS, slots.size(), true)) return ItemStack.EMPTY;
        } else if (AetherCrystalGeneratorBlockEntity.fuelTicks(current) > 0) {
            if (!moveItemStackTo(current, 0, 1, false)) return ItemStack.EMPTY;
        } else if (current.getItem() instanceof PortalGunItem) {
            if (!moveItemStackTo(current, 1, 2, false)) return ItemStack.EMPTY;
        } else {
            return ItemStack.EMPTY;
        }
        if (current.isEmpty()) slot.set(ItemStack.EMPTY); else slot.setChanged();
        return original;
    }

    @Override
    public boolean stillValid(Player player) {
        return player.level().getBlockEntity(pos) instanceof AetherCrystalGeneratorBlockEntity
                && player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= 64.0;
    }
}