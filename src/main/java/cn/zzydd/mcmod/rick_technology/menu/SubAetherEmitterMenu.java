package cn.zzydd.mcmod.rick_technology.menu;

import cn.zzydd.mcmod.rick_technology.block.entity.SubAetherEmitterBlockEntity;
import cn.zzydd.mcmod.rick_technology.block.entity.EmitterTier;
import cn.zzydd.mcmod.rick_technology.registry.ModMenus;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.item.ItemStack;

public final class SubAetherEmitterMenu extends AbstractContainerMenu {
    private BlockPos pos;
    private final SplitIntData energyData;
    private final DataSlot radiusData;
    private final SplitIntData costData;
    private final DataSlot activeData;
    private final DataSlot redstoneModeData;
    private EmitterTier tier;

    public SubAetherEmitterMenu(int id, Inventory inventory, FriendlyByteBuf buffer) {
        // Forge 1.20.1 menus get an empty buffer; the position/tier arrive via MenuOpenDataPayload.
        this(id, inventory, BlockPos.ZERO, null, 0, 0, EmitterTier.SUB_AETHER);
    }

    public void setClientOpenData(BlockPos pos, int tier, int radius, int redstoneMode) {
        this.pos = pos;
        this.tier = EmitterTier.byId(tier);
        if (radiusData != null) radiusData.set(radius);
        if (redstoneModeData != null) redstoneModeData.set(redstoneMode);
    }

    public SubAetherEmitterMenu(int id, Inventory inventory, SubAetherEmitterBlockEntity emitter) {
        this(id, inventory, emitter.getBlockPos(), emitter, emitter.radius(), emitter.redstoneMode().ordinal(), emitter.tier());
    }

    private SubAetherEmitterMenu(
            int id, Inventory inventory, BlockPos pos, SubAetherEmitterBlockEntity emitter,
            int initialRadius, int initialRedstoneMode, EmitterTier tier
    ) {
        super(ModMenus.SUB_AETHER_EMITTER.get(), id);
        this.pos = pos;
        this.tier = tier;
        energyData = emitter == null
                ? SplitIntData.client(0)
                : SplitIntData.server(emitter::getEnergyStored);
        addDataSlot(energyData.lowSlot());
        addDataSlot(energyData.highSlot());
        radiusData = addDataSlot(getter(emitter, 1));
        costData = emitter == null
                ? SplitIntData.client(0)
                : SplitIntData.server(emitter::energyCost);
        addDataSlot(costData.lowSlot());
        addDataSlot(costData.highSlot());
        activeData = addDataSlot(getter(emitter, 3));
        redstoneModeData = addDataSlot(getter(emitter, 4));
        if (emitter == null) radiusData.set(initialRadius);
        if (emitter == null) redstoneModeData.set(initialRedstoneMode);
    }

    private static DataSlot getter(SubAetherEmitterBlockEntity emitter, int index) {
        if (emitter == null) return DataSlot.standalone();
        return new DataSlot() {
            @Override public int get() {
                return switch (index) {
                    case 1 -> emitter.radius();
                    case 3 -> emitter.active() ? 1 : 0;
                    default -> emitter.redstoneMode().ordinal();
                };
            }
            @Override public void set(int value) { }
        };
    }

    public BlockPos pos() { return pos; }
    public int energy() { return energyData.get(); }
    public int radius() { return radiusData.get(); }
    public int energyCost() { return costData.get(); }
    public boolean active() { return activeData.get() != 0; }
    public int redstoneMode() { return redstoneModeData.get(); }
    public EmitterTier tier() { return tier; }

    @Override public ItemStack quickMoveStack(Player player, int index) { return ItemStack.EMPTY; }
    @Override public boolean stillValid(Player player) {
        return player.level().getBlockEntity(pos) instanceof SubAetherEmitterBlockEntity emitter
                && emitter.tier() == tier
                && player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= 64.0;
    }
}