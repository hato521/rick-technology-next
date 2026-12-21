package cn.zzydd.mcmod.rick_technology.api;

import cn.zzydd.mcmod.rick_technology.item.gun.*;
import com.mojang.datafixers.util.Pair;
import net.minecraft.network.protocol.game.*;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.lang.ref.WeakReference;
import java.util.List;

/** Owner and tracking clients receive ordinary balance via vanilla inventory/equipment snapshots.
 * The green holder has a numerical display, while observers only need tier changes for the core. */
@Mod.EventBusSubscriber(modid="rick_technology")
public final class GunFluidView {
    private GunFluidView(){}
    public static int tier(int amount,int capacity){
        return amount<=0||capacity<=0?0:(int)((5L*Math.min(amount,capacity)+capacity-1)/capacity);
    }
    public static void install(){PortalFluidAccounts.onChanged(GunFluidView::changed);}
    static void observe(PortalFluidBilling.Account account,LivingEntity holder,ItemStack gun,int slot) {
        account.viewer=new WeakReference<>(holder);account.displaySlot=slot;
        account.displayTier=tier(account.ordinaryFluid(),((PortalGunItem)gun.getItem()).tier().defaultFuelCapacity());
        account.displayOrdinary=account.ordinaryFluid();
    }
    private static void changed(ItemStack gun,int ordinary){
        var account=PortalFluidBilling.account(gun);
        if(account==null||account.viewer==null)return;
        var holder=account.viewer.get();
        if(holder==null||!(holder.level() instanceof ServerLevel level)||!level.getServer().isSameThread())return;
        int next=tier(ordinary,((PortalGunItem)gun.getItem()).tier().defaultFuelCapacity());
        var slot=hand(holder,gun);
        boolean tierChanged=next!=account.displayTier;
        boolean numberChanged=slot!=null && holder instanceof ServerPlayer && ((PortalGunItem)gun.getItem()).tier()==PortalGunTier.RICK
                && ordinary!=account.displayOrdinary;
        account.displayTier=next;account.displayOrdinary=ordinary;
        if(!tierChanged&&!numberChanged)return;
        publish(holder,level,gun,slot,account.displaySlot,tierChanged);
    }
    // 主控菜单没有玩家槽。换模也要即时更新持枪人和追踪者，并保留活动账户的当前读数。
    static void refreshAppearance(ServerPlayer holder,ItemStack gun){
        publish(holder,holder.serverLevel(),gun,hand(holder,gun),-1,true);
    }
    private static void publish(LivingEntity holder,ServerLevel level,ItemStack gun,EquipmentSlot slot,int storedSlot,boolean equipment){
        ItemStack copy=PortalFluidBilling.forSave(gun,gun);
        if(holder instanceof ServerPlayer player){
            int index=slot==EquipmentSlot.MAINHAND?player.getInventory().selected:slot==EquipmentSlot.OFFHAND?40:storedSlot;
            if(index>=0 && index<player.getInventory().getContainerSize() && player.getInventory().getItem(index)==gun)
                player.connection.send(new ClientboundContainerSetSlotPacket(-2,0,index,copy));
        }
        if(equipment&&slot!=null)level.getChunkSource().broadcast(holder,new ClientboundSetEquipmentPacket(holder.getId(),List.of(Pair.of(slot,copy))));
    }
    private static EquipmentSlot hand(LivingEntity holder,ItemStack stack){
        if(holder.getMainHandItem()==stack)return EquipmentSlot.MAINHAND;
        return holder.getOffhandItem()==stack?EquipmentSlot.OFFHAND:null;
    }
    @SubscribeEvent public static void track(PlayerEvent.StartTracking event){
        if(!(event.getEntity() instanceof ServerPlayer watcher)||!(event.getTarget() instanceof LivingEntity holder))return;
        for(var slot:List.of(EquipmentSlot.MAINHAND,EquipmentSlot.OFFHAND)){
            var gun=holder.getItemBySlot(slot);
            if(PortalFluidBilling.account(gun)!=null)watcher.connection.send(new ClientboundSetEquipmentPacket(holder.getId(),
                    List.of(Pair.of(slot,PortalFluidBilling.forSave(gun,gun)))));
        }
    }
}
