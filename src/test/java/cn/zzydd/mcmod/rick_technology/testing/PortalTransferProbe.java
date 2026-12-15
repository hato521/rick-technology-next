package cn.zzydd.mcmod.rick_technology.testing;

import cn.zzydd.mcmod.rick_technology.api.PortalFluidTransferEvent;
import cn.zzydd.mcmod.rick_technology.item.gun.*;
import cn.zzydd.mcmod.rick_technology.registry.ModItems;
import com.mojang.authlib.GameProfile;
import java.util.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Disposable Forge server fixture using the same two hand/item entry points as normal play. */
@Mod("bottle_transfer_probe")
public final class PortalTransferProbe {
    private final List<Integer> receipts=new ArrayList<>();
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
        }catch(Throwable failure){System.out.println("CROUCH_TRANSFER_FAIL "+failure);failure.printStackTrace();}
        finally{e.getServer().halt(false);}
    }
    private static void require(boolean value,String why){if(!value)throw new AssertionError(why);}
}
