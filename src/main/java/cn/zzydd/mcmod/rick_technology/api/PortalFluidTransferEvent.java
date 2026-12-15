package cn.zzydd.mcmod.rick_technology.api;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.eventbus.api.Event;

/** Posted once on the Forge bus, on the server thread, after the hand, inventory and ordinary account commit.
 * Positive movedToGun is filling, negative is bottling. */
public final class PortalFluidTransferEvent extends Event {
    public final ServerPlayer player;
    public final ItemStack gun;
    public final int movedToGun;
    public final int balance;

    public PortalFluidTransferEvent(ServerPlayer player, ItemStack gun, int movedToGun, int balance) {
        this.player = player;
        this.gun = gun;
        this.movedToGun = movedToGun;
        this.balance = balance;
    }
}
