package cn.zzydd.mcmod.rick_technology.block.entity;

import cn.zzydd.mcmod.rick_technology.advancement.ModAdvancements;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem;
import cn.zzydd.mcmod.rick_technology.menu.AetherCrystalGeneratorMenu;
import cn.zzydd.mcmod.rick_technology.registry.ModBlockEntities;
import cn.zzydd.mcmod.rick_technology.registry.ModItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.items.ItemStackHandler;
import javax.annotation.Nullable;

import java.util.UUID;

public final class AetherCrystalGeneratorBlockEntity extends BlockEntity implements MenuProvider, IEnergyStorage {
    // All generator numbers are server-configurable.
    public static int capacity() {
        return cn.zzydd.mcmod.rick_technology.config.ServerConfig.generatorCapacity();
    }

    public static int generationRate() {
        return cn.zzydd.mcmod.rick_technology.config.ServerConfig.generatorGenerateRate();
    }

    public static int outputRate() {
        return cn.zzydd.mcmod.rick_technology.config.ServerConfig.generatorOutputRate();
    }

    public static int maxFuelEnergy() {
        return saturatedEnergy(
                (long) cn.zzydd.mcmod.rick_technology.config.ServerConfig.generatorSuperAetherCrystalMinutes()
                        * 1200L,
                cn.zzydd.mcmod.rick_technology.config.ServerConfig.generatorGenerateRate());
    }

    public static final int FUEL_LOAD_INTERVAL = 1;
    public static final int FUEL_SLOT = 0;
    public static final int CHARGE_SLOT = 1;

    private final ItemStackHandler items = new ItemStackHandler(2) {
        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return slot == FUEL_SLOT ? fuelTicks(stack) > 0 : stack.getItem() instanceof PortalGunItem;
        }

        @Override
        public int getSlotLimit(int slot) {
            return slot == CHARGE_SLOT ? 1 : super.getSlotLimit(slot);
        }

        @Override
        protected void onContentsChanged(int slot) {
            setChanged();
        }
    };

    private int energy;
    private int fuelEnergyRemaining;
    private int fuelLoadCooldown;
    private boolean active;
    private long outputTick = Long.MIN_VALUE;
    private int gunOutputThisTick;
    private int externalOutputThisTick;
    @Nullable
    private UUID lastUserId;

    public AetherCrystalGeneratorBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.AETHER_CRYSTAL_GENERATOR.get(), pos, state);
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, AetherCrystalGeneratorBlockEntity generator) {
        generator.resetOutputCounter(level.getGameTime());
        boolean wasActive = generator.active;
        int capacity = capacity();
        int maximumFuel = maxFuelEnergy();
        if (generator.energy > capacity) {
            generator.energy = capacity;
            generator.setChanged();
        }
        if (generator.fuelEnergyRemaining > maximumFuel) {
            generator.fuelEnergyRemaining = maximumFuel;
            generator.setChanged();
        }
        if (generator.fuelLoadCooldown > 0) generator.fuelLoadCooldown--;
        generator.ensureFuelLoaded();
        generator.active = false;

        // Consumers always draw from the buffer first; generation replenishes it afterwards.
        if (generator.energy > 0) {
            generator.chargeGun();
            generator.pushToNeighbors();
        }

        if (generator.energy < capacity() && generator.fuelEnergyRemaining > 0) {
            int generated = Math.min(generationRate(),
                    Math.min(capacity() - generator.energy, generator.fuelEnergyRemaining));
            generator.energy += generated;
            generator.fuelEnergyRemaining -= generated;
            generator.active = generated > 0;
            if (generated > 0 && level instanceof ServerLevel serverLevel && generator.lastUserId != null) {
                ServerPlayer player = serverLevel.getServer().getPlayerList().getPlayer(generator.lastUserId);
                if (player != null) {
                    ModAdvancements.grant(player, ModAdvancements.AETHER_ENERGY);
                    generator.lastUserId = null;
                }
            }
            generator.setChanged();
        }
        if (wasActive != generator.active) generator.setChanged();
    }

    private void ensureFuelLoaded() {
        if (fuelLoadCooldown > 0) return;
        ItemStack fuel = items.getStackInSlot(FUEL_SLOT);
        int addedEnergy = fuelEnergy(fuel);
        int availableFuelSpace = Math.max(0, maxFuelEnergy() - fuelEnergyRemaining);
        if (!fuel.isEmpty() && addedEnergy > 0 && addedEnergy <= availableFuelSpace) {
            fuel.shrink(1);
            fuelEnergyRemaining += addedEnergy;
            fuelLoadCooldown = FUEL_LOAD_INTERVAL;
            setChanged();
        }
    }

    public static int fuelTicks(ItemStack stack) {
        if (stack.is(ModItems.AETHER_CRYSTAL.get()))
            return saturatedTicks(cn.zzydd.mcmod.rick_technology.config.ServerConfig.generatorAetherCrystalMinutes());
        if (stack.is(ModItems.SUB_AETHER_CRYSTAL.get()))
            return saturatedTicks(cn.zzydd.mcmod.rick_technology.config.ServerConfig.generatorSubAetherCrystalMinutes());
        if (stack.is(ModItems.SUPER_AETHER_CRYSTAL.get()))
            return saturatedTicks(cn.zzydd.mcmod.rick_technology.config.ServerConfig.generatorSuperAetherCrystalMinutes());
        return 0;
    }

    public static int fuelEnergy(ItemStack stack) {
        return saturatedEnergy(fuelTicks(stack), generationRate());
    }

    private static int saturatedTicks(int minutes) {
        return (int)Math.min(Integer.MAX_VALUE, Math.max(0L, (long)minutes * 1200L));
    }

    private static int saturatedEnergy(long ticks, int rate) {
        long energy = Math.max(0L, ticks) * Math.max(0L, rate);
        return (int)Math.min(Integer.MAX_VALUE, energy);
    }

    private void chargeGun() {
        ItemStack stack = items.getStackInSlot(CHARGE_SLOT);
        IEnergyStorage storage = stack.getCapability(ForgeCapabilities.ENERGY).orElse(null);
        if (storage == null) return;
        int available = Math.min(energy, outputRate() - gunOutputThisTick);
        int sent = storage.receiveEnergy(available, false);
        if (sent > 0) {
            energy -= sent;
            gunOutputThisTick += sent;
            setChanged();
        }
    }

    private void pushToNeighbors() {
        if (!(level instanceof ServerLevel serverLevel)) return;
        for (Direction direction : Direction.values()) {
            int available = availableExternalOutput();
            if (available <= 0) break;
            BlockEntity neighbor = serverLevel.getBlockEntity(worldPosition.relative(direction));
            if (neighbor == null) continue;
            IEnergyStorage target = neighbor.getCapability(ForgeCapabilities.ENERGY, direction.getOpposite())
                    .orElse(null);
            if (target != null && target.canReceive()) consumeExternalOutput(target.receiveEnergy(available, false));
        }
    }

    private int availableExternalOutput() {
        return Math.min(energy, Math.max(0, outputRate() - externalOutputThisTick));
    }

    private void consumeExternalOutput(int amount) {
        amount = Math.min(amount, availableExternalOutput());
        if (amount <= 0) return;
        energy -= amount;
        externalOutputThisTick += amount;
        setChanged();
    }

    private void resetOutputCounter(long gameTime) {
        if (outputTick != gameTime) {
            outputTick = gameTime;
            gunOutputThisTick = 0;
            externalOutputThisTick = 0;
        }
    }

    public ItemStackHandler items() { return items; }
    public int burnTimeRemaining() { return fuelEnergyRemaining; }
    public int burnTimeTotal() { return maxFuelEnergy(); }
    public boolean active() { return active; }

    public void restoreStoredState(int storedEnergy, int fuelEnergy) {
        energy = Mth.clamp(storedEnergy, 0, capacity());
        fuelEnergyRemaining = Mth.clamp(fuelEnergy, 0, maxFuelEnergy());
        fuelLoadCooldown = 0;
        setChanged();
    }

    public void recordUser(ServerPlayer player) {
        lastUserId = player.getUUID();
    }

    public SimpleContainer asContainer() {
        SimpleContainer container = new SimpleContainer(items.getSlots());
        for (int slot = 0; slot < items.getSlots(); slot++) container.setItem(slot, items.getStackInSlot(slot));
        return container;
    }

    @Override
    public Component getDisplayName() {
        return Component.translatable("container.rick_technology.aether_crystal_generator");
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int id, Inventory inventory, Player player) {
        return new AetherCrystalGeneratorMenu(id, inventory, this);
    }

    @Override
    public <T> LazyOptional<T> getCapability(Capability<T> capability, @Nullable Direction side) {
        if (capability == ForgeCapabilities.ENERGY) {
            return ForgeCapabilities.ENERGY.orEmpty(capability, LazyOptional.of(() -> (IEnergyStorage) this));
        }
        return super.getCapability(capability, side);
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        energy = Mth.clamp(tag.getInt("Energy"), 0, capacity());
        if (tag.contains("FuelEnergy")) {
            fuelEnergyRemaining = Mth.clamp(tag.getInt("FuelEnergy"), 0, maxFuelEnergy());
        } else {
            // Preserve generators placed during the initial test build, where fuel was stored as ticks.
            fuelEnergyRemaining = (int) Math.min(
                    (long) Math.max(0, tag.getInt("BurnTime")) * generationRate(), (long) maxFuelEnergy());
        }
        fuelLoadCooldown = Mth.clamp(tag.getInt("FuelLoadCooldown"), 0, FUEL_LOAD_INTERVAL);
        items.deserializeNBT(tag.getCompound("Inventory"));
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.putInt("Energy", energy);
        tag.putInt("FuelEnergy", fuelEnergyRemaining);
        tag.putInt("FuelLoadCooldown", fuelLoadCooldown);
        tag.put("Inventory", items.serializeNBT());
    }

    @Override public int receiveEnergy(int maxReceive, boolean simulate) { return 0; }

    @Override
    public int extractEnergy(int maxExtract, boolean simulate) {
        if (level != null) resetOutputCounter(level.getGameTime());
        int extracted = Math.min(Math.max(0, maxExtract), availableExternalOutput());
        if (!simulate) consumeExternalOutput(extracted);
        return extracted;
    }

    @Override public int getEnergyStored() { return energy; }
    @Override public int getMaxEnergyStored() { return capacity(); }
    @Override public boolean canExtract() { return true; }
    @Override public boolean canReceive() { return false; }
}
