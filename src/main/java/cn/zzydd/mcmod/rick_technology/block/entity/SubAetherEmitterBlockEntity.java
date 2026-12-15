package cn.zzydd.mcmod.rick_technology.block.entity;

import cn.zzydd.mcmod.rick_technology.config.ServerConfig;
import cn.zzydd.mcmod.rick_technology.menu.SubAetherEmitterMenu;
import cn.zzydd.mcmod.rick_technology.registry.ModBlockEntities;
import cn.zzydd.mcmod.rick_technology.world.SubAetherInterference;
import cn.zzydd.mcmod.rick_technology.portal.PortalPairService;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.energy.IEnergyStorage;
import javax.annotation.Nullable;

public final class SubAetherEmitterBlockEntity extends BlockEntity implements MenuProvider, IEnergyStorage {
    private int energy;
    private int radius;
    private boolean active;
    private boolean interferenceScanRequired = true;
    private EmitterRedstoneMode redstoneMode = EmitterRedstoneMode.IGNORED;

    public SubAetherEmitterBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.SUB_AETHER_EMITTER.get(), pos, state);
        radius = tier().defaultRadius();
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, SubAetherEmitterBlockEntity emitter) {
        int capacity = emitter.tier().capacity();
        if (emitter.energy > capacity) {
            emitter.energy = capacity;
            emitter.setChanged();
        }
        if (emitter.radius < emitter.tier().minRadius()
                || emitter.radius > ServerConfig.maxEmitterRadius(emitter.tier())) {
            emitter.setRadius(emitter.radius);
        }
        int cost = emitter.energyCost();
        boolean wasActive = emitter.active;
        emitter.active = emitter.energy >= cost && emitter.redstoneMode.allowsOperation(level, pos);
        if (emitter.active) {
            emitter.energy -= cost;
            emitter.setChanged();
            if (!wasActive || emitter.interferenceScanRequired) {
                PortalPairService.closeInterferedPortals(
                        level, pos.getCenter(), emitter.radius, emitter.tier().blocksAllPortalGuns());
                emitter.interferenceScanRequired = false;
            }
        } else if (wasActive) {
            emitter.interferenceScanRequired = true;
            emitter.setChanged();
        }
    }

    public int radius() { return radius; }
    public boolean active() { return active; }
    public EmitterRedstoneMode redstoneMode() { return redstoneMode; }
    public EmitterTier tier() {
        return getBlockState().is(cn.zzydd.mcmod.rick_technology.registry.ModBlocks.SUPER_AETHER_EMITTER.get())
                ? EmitterTier.SUPER_AETHER : EmitterTier.SUB_AETHER;
    }
    public int energyCost() { return tier().energyCost(radius); }

    public void setRadius(int radius) {
        this.radius = Mth.clamp(radius, tier().minRadius(), ServerConfig.maxEmitterRadius(tier()));
        interferenceScanRequired = true;
        setChanged();
    }

    public void setRedstoneMode(EmitterRedstoneMode redstoneMode) {
        this.redstoneMode = redstoneMode;
        interferenceScanRequired = true;
        setChanged();
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null && !level.isClientSide) {
            active = false;
            interferenceScanRequired = true;
            SubAetherInterference.register(this);
        }
    }

    @Override
    public void setRemoved() {
        SubAetherInterference.unregister(this);
        super.setRemoved();
    }

    @Override
    public Component getDisplayName() {
        return Component.translatable(tier() == EmitterTier.SUPER_AETHER
                ? "container.rick_technology.super_aether_emitter"
                : "container.rick_technology.sub_aether_emitter");
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int containerId, Inventory inventory, Player player) {
        return new SubAetherEmitterMenu(containerId, inventory, this);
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
        energy = Mth.clamp(tag.getInt("Energy"), 0, tier().capacity());
        radius = Mth.clamp(tag.getInt("Radius"), tier().minRadius(), ServerConfig.maxEmitterRadius(tier()));
        if (!tag.contains("Radius")) radius = tier().defaultRadius();
        active = false;
        interferenceScanRequired = true;
        redstoneMode = EmitterRedstoneMode.byId(tag.getInt("RedstoneMode"));
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.putInt("Energy", energy);
        tag.putInt("Radius", radius);
        tag.putInt("RedstoneMode", redstoneMode.ordinal());
    }

    @Override
    public int receiveEnergy(int maxReceive, boolean simulate) {
        // Ported from 1.21.1: no per-tick receive cap; only the caller's offered
        // amount and the remaining capacity limit how much can be inserted.
        int received = Math.min(Math.max(0, maxReceive), Math.max(0, tier().capacity() - energy));
        if (!simulate && received > 0) {
            energy += received;
            setChanged();
        }
        return received;
    }

    @Override public int extractEnergy(int maxExtract, boolean simulate) { return 0; }
    @Override public int getEnergyStored() { return energy; }
    @Override public int getMaxEnergyStored() { return tier().capacity(); }
    @Override public boolean canExtract() { return false; }
    @Override public boolean canReceive() { return true; }
}
