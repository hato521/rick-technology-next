package cn.zzydd.mcmod.rick_technology.testing;

import cn.zzydd.mcmod.rick_technology.api.PortalFluidTransferEvent;
import cn.zzydd.mcmod.rick_technology.item.PortalFluidItem;
import cn.zzydd.mcmod.rick_technology.item.gun.*;
import cn.zzydd.mcmod.rick_technology.registry.ModItems;
import com.mojang.authlib.GameProfile;
import java.util.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.*;
import net.minecraft.world.level.GameType;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Disposable Forge server fixture using the same two hand/item entry points as normal play. */
@Mod("bottle_transfer_probe")
public final class PortalTransferProbe {
    private final List<Integer> receipts=new ArrayList<>();
    private boolean veto;
    @SubscribeEvent(priority = EventPriority.HIGH)
    public void vetoUse(PlayerInteractEvent.RightClickItem event) {
        if (!veto) return;
        event.setCancellationResult(InteractionResult.FAIL);
        event.setCanceled(true);
    }
    public PortalTransferProbe(){MinecraftForge.EVENT_BUS.register(this);}
    @SubscribeEvent public void transferred(PortalFluidTransferEvent e){receipts.add(e.movedToGun);}
    @SubscribeEvent public void check(ServerStartedEvent e){
        try {
            var world=e.getServer().overworld();
            var p=FakePlayerFactory.get(world,new GameProfile(UUID.randomUUID(),"TransferProbe"));
            var tier=PortalGunTier.RICK;
            var gun=new ItemStack(ModItems.RICK_PORTAL_GUN.get());
            var fluid=ModItems.GREEN_PORTAL_REAGENT.get();var bottle=new ItemStack(fluid);
            var hand=InteractionHand.MAIN_HAND;var other=InteractionHand.OFF_HAND;
            PortalGunData.setFluid(gun,62,tier);fluid.fillBottle(bottle,65);
            p.setItemInHand(hand,bottle);p.setItemInHand(other,gun);p.setShiftKeyDown(false);
            p.getMainHandItem().use(world,p,hand);
            require(PortalGunData.fluid(gun)==65 && fluid.contents(p.getMainHandItem())==62,"standing fill=3");
            p.setShiftKeyDown(true);p.getMainHandItem().use(world,p,hand);
            require(PortalGunData.fluid(gun)==100 && fluid.contents(p.getMainHandItem())==27,"crouching fill=35 with bottle remainder");
            var remainder=p.getMainHandItem();p.setItemInHand(hand,gun);p.setItemInHand(other,remainder);
            p.setShiftKeyDown(false);gun.use(world,p,hand);
            require(PortalGunData.fluid(gun)==97 && fluid.contents(p.getOffhandItem())==30,"standing drain=3");
            p.setShiftKeyDown(true);gun.use(world,p,hand);
            require(PortalGunData.fluid(gun)==27 && fluid.contents(p.getOffhandItem())==100,"crouching drain=70");
            gun.use(world,p,hand);
            p.setItemInHand(other,new ItemStack(Items.GLASS_BOTTLE,2));gun.use(world,p,hand);
            require(PortalGunData.fluid(gun)==0 && fluid.contents(p.getOffhandItem())==27
                    && p.getInventory().countItem(Items.GLASS_BOTTLE)==1,"empty gun and preserve extra bottle");
            remainder=p.getOffhandItem();p.setItemInHand(hand,remainder);p.setItemInHand(other,gun);remainder.use(world,p,hand);
            require(p.getMainHandItem().is(Items.GLASS_BOTTLE)&&PortalGunData.fluid(gun)==27,"empty working bottle");
            require(receipts.equals(List.of(3,35,-3,-70,-27,27)),"one receipt for each committed transfer "+receipts);
            System.out.println("CROUCH_TRANSFER_PASS receipts="+receipts);
            for (GameType mode : List.of(GameType.SURVIVAL, GameType.CREATIVE)) {
                p.setGameMode(mode);
                require(p.gameMode.getGameModeForPlayer() == mode, "game mode " + mode);
                stacked(p, ModItems.PROTOTYPE_PORTAL_GUN.get(), ModItems.BLUE_PORTAL_REAGENT.get());
                stacked(p, ModItems.RICK_PORTAL_GUN.get(), ModItems.GREEN_PORTAL_REAGENT.get());
                stacked(p, ModItems.EVIL_MORTY_PORTAL_GUN.get(), ModItems.YELLOW_PORTAL_REAGENT.get());
            }
            System.out.println("STACK_TRANSFER_PASS");
        }catch(Throwable failure){System.out.println("CROUCH_TRANSFER_FAIL "+failure);failure.printStackTrace();}
        finally{e.getServer().halt(false);}
    }
    private static ItemStack bottle(PortalFluidItem fluid, int uses, int count) {
        if (uses == 0) return new ItemStack(Items.GLASS_BOTTLE, count);
        ItemStack stack = new ItemStack(fluid, count);
        fluid.fillBottle(stack, uses);
        return stack;
    }

    // Calling ItemStack.use directly misses vanilla's post-use creative count restoration.
    private static InteractionResult rightClick(ServerPlayer p) {
        return p.gameMode.useItem(p, p.level(), p.getMainHandItem(), InteractionHand.MAIN_HAND);
    }

    private void stacked(ServerPlayer p, PortalGunItem item, PortalFluidItem fluid) {
        int capacity = fluid.capacity();
        for (boolean fill : List.of(true, false)) {
            for (boolean crouch : List.of(false, true)) {
                int amount = crouch ? capacity : 3;
                int before = fill ? 0 : capacity;
                int delta = fill ? amount : -amount;
                var hand = fill ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
                var gun = new ItemStack(item);
                PortalGunData.setFluid(gun, before, item.tier());
                var input = bottle(fluid, fill ? capacity : 0, 16);
                var output = bottle(fluid, fill ? capacity - amount : amount, 1);
                var inv = p.getInventory();
                inv.clearContent();
                inv.selected = 5;
                for (int i = 0; i < inv.items.size(); i++) inv.items.set(i, new ItemStack(Items.STONE, 64));
                p.setItemInHand(hand, input.copy());
                p.setItemInHand(fill ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND, gun);
                p.setShiftKeyDown(crouch);
                receipts.clear();

                // The spare stack is one place short. A failed first choice must not move even one bottle.
                var spare = input.copyWithCount(input.getMaxStackSize() - 14);
                inv.items.set(0, spare.copy());
                var named = output.copy().setHoverName(Component.literal("reserved"));
                inv.items.set(1, named.copy());
                var full = output.copyWithCount(output.getMaxStackSize());
                inv.items.set(2, full.copy());
                String label = p.gameMode.getGameModeForPlayer() + " " + item.tier() + " fill=" + fill + " crouch=" + crouch;
                require(rightClick(p) == InteractionResult.FAIL,
                        "no compatible slot " + label);
                require(ItemStack.matches(input, p.getItemInHand(hand)) && ItemStack.matches(spare, inv.items.get(0))
                        && ItemStack.matches(named, inv.items.get(1)) && ItemStack.matches(full, inv.items.get(2))
                        && PortalGunData.fluid(gun) == before && receipts.isEmpty(), "non-atomic rejection " + label);

                inv.items.set(35, output.copyWithCount(output.getMaxStackSize() - 1));
                veto = true;
                try {
                    require(rightClick(p) == InteractionResult.FAIL && receipts.isEmpty()
                            && PortalGunData.fluid(gun) == before && ItemStack.matches(input, p.getItemInHand(hand))
                            && inv.items.get(35).getCount() == output.getMaxStackSize() - 1, "Forge veto " + label);
                } finally {
                    veto = false;
                }
                require(rightClick(p) == InteractionResult.CONSUME,
                        "merge last slot " + label);
                require(ItemStack.matches(input.copyWithCount(15), p.getItemInHand(hand))
                        && ItemStack.matches(spare, inv.items.get(0)) && ItemStack.matches(named, inv.items.get(1))
                        && ItemStack.matches(full, inv.items.get(2)) && ItemStack.matches(full, inv.items.get(35))
                        && PortalGunData.fluid(gun) == before + delta && receipts.equals(List.of(delta)), "merge " + label);

                // Exactly enough space for the untouched bottles: prefer the working bottle in hand.
                PortalGunData.setFluid(gun, before, item.tier());
                p.setItemInHand(hand, input.copy());
                inv.items.get(0).shrink(1);
                inv.items.get(35).shrink(1);
                require(rightClick(p) == InteractionResult.CONSUME, "keep in hand " + label);
                require(ItemStack.matches(output, p.getItemInHand(hand))
                        && ItemStack.matches(input.copyWithCount(input.getMaxStackSize()), inv.items.get(0))
                        && inv.items.get(35).getCount() == output.getMaxStackSize() - 1
                        && PortalGunData.fluid(gun) == before + delta && receipts.equals(List.of(delta, delta)),
                        "working bottle priority " + label);
                System.out.println("STACK_TRANSFER " + label + " receipts=" + receipts);
            }
        }
    }

    private static void require(boolean value,String why){if(!value)throw new AssertionError(why);}
}
