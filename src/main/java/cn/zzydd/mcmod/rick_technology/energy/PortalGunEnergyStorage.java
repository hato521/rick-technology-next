package cn.zzydd.mcmod.rick_technology.energy;

import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.energy.IEnergyStorage;

public final class PortalGunEnergyStorage implements IEnergyStorage {
    private final ItemStack stack;
    private final PortalGunItem item;

    public PortalGunEnergyStorage(ItemStack stack, PortalGunItem item) {
        this.stack = stack;
        this.item = item;
    }

    @Override
    public int receiveEnergy(int maxReceive, boolean simulate) {
        int stored = getEnergyStored();
        int received = Math.min(Math.max(0, maxReceive), Math.max(0, getMaxEnergyStored() - stored));
        if (!simulate && received > 0) PortalGunData.setEnergy(stack, stored + received, item.tier());
        return received;
    }

    @Override public int extractEnergy(int maxExtract, boolean simulate) { return 0; }
    @Override public int getEnergyStored() { return PortalGunData.energy(stack); }
    @Override public int getMaxEnergyStored() { return item.tier().defaultEnergyCapacity(); }
    @Override public boolean canExtract() { return false; }
    @Override public boolean canReceive() { return true; }
}
