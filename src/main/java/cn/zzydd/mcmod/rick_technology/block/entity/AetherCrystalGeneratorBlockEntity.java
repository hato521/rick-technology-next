package cn.zzydd.mcmod.rick_technology.block.entity;

import cn.zzydd.mcmod.rick_technology.advancement.ModAdvancements;
import cn.zzydd.mcmod.rick_technology.config.ServerConfig;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem;
import cn.zzydd.mcmod.rick_technology.menu.AetherCrystalGeneratorMenu;
import cn.zzydd.mcmod.rick_technology.registry.ModBlockEntities;
import cn.zzydd.mcmod.rick_technology.registry.ModItems;
import cn.zzydd.mcmod.rick_technology.registry.ModBlocks;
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
        return ServerConfig.generatorCapacity();
    }

    public static int generationRate() {
        return ServerConfig.generatorGenerateRate();
    }

    public static int outputRate() {
        return ServerConfig.generatorOutputRate();
    }

    public static int maxFuelEnergy() {
        // 三种时长可分别配置。空仓必须能按整颗装下其中任意一种，换算和单颗计价共用饱和上限。
        int minutes = Math.max(ServerConfig.generatorAetherCrystalMinutes(),
                Math.max(ServerConfig.generatorSubAetherCrystalMinutes(), ServerConfig.generatorSuperAetherCrystalMinutes()));
        return saturatedEnergy(saturatedTicks(minutes), generationRate());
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
        if (generator.fuelLoadCooldown > 0) generator.fuelLoadCooldown--;
        generator.ensureFuelLoaded();
        generator.active = false;

        // Consumers always draw from the buffer first; generation replenishes it afterwards.
        if (generator.energy > 0) {
            generator.chargeGun();
            generator.pushToNeighbors();
        }

        int space = capacity() - generator.energy;
        if (space > 0 && generator.fuelEnergyRemaining > 0) {
            int generated = Math.min(generationRate(), Math.min(space, generator.fuelEnergyRemaining));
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
        if (fuel.isEmpty()) return;
        int space = maxFuelEnergy() - fuelEnergyRemaining;
        if (space <= 0) return;
        int addedEnergy = fuelEnergy(fuel);
        if (addedEnergy > 0 && addedEnergy <= space) {
            fuel.shrink(1);
            fuelEnergyRemaining += addedEnergy;
            fuelLoadCooldown = FUEL_LOAD_INTERVAL;
            setChanged();
        }
    }

    public static int fuelTicks(ItemStack stack) {
        if (stack.is(ModItems.AETHER_CRYSTAL.get()))
            return saturatedTicks(ServerConfig.generatorAetherCrystalMinutes());
        if (stack.is(ModItems.SUB_AETHER_CRYSTAL.get()))
            return saturatedTicks(ServerConfig.generatorSubAetherCrystalMinutes());
        if (stack.is(ModItems.SUPER_AETHER_CRYSTAL.get()))
            return saturatedTicks(ServerConfig.generatorSuperAetherCrystalMinutes());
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
            var pos=worldPosition.relative(direction);
            if(!serverLevel.hasChunkAt(pos))continue;
            var block=serverLevel.getBlockState(pos);
            if(block.is(ModBlocks.GUN_CABINET.get())){
                // 上半格没有方块实体。直贴时转交给下半格，和相邻设备共用发电机原来的对外额度。
                consumeExternalOutput(CabinetPower.deliver(serverLevel,pos,block,direction.getOpposite(),available));
                continue;
            }
            BlockEntity neighbor = serverLevel.getBlockEntity(pos);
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

    // 降容只限制新装填和新发电。拆装与区块读档都须保留尚未用完的超额储备。
    private void restoreReserves(int storedEnergy, int fuelEnergy) {
        energy = Math.max(0, storedEnergy);
        fuelEnergyRemaining = Math.max(0, fuelEnergy);
    }

    public void restoreStoredState(int storedEnergy, int fuelEnergy) {
        restoreReserves(storedEnergy, fuelEnergy);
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
        // 早期试验版用 BurnTime 记录剩余刻数，已有 FuelEnergy 时直接读取 FE。
        int fuel = tag.contains("FuelEnergy") ? tag.getInt("FuelEnergy")
                : saturatedEnergy(tag.getInt("BurnTime"), generationRate());
        restoreReserves(tag.getInt("Energy"), fuel);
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
