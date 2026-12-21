package cn.zzydd.mcmod.rick_technology.block.entity;

import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.IEnergyStorage;
import java.util.*;

import static cn.zzydd.mcmod.rick_technology.block.GunCabinetBlock.*;

/** 没有 FE 缓冲或通用电缆接口。由本体发电机的邻面输出主动触发，只结算物品真正接收的部分。 */
public final class CabinetPower {
    private final List<Receiver> receivers=new ArrayList<>();
    private boolean dirty=true;
    private int cursor,blue,green,yellow;
    private static final class Receiver {
        final ItemStack item;
        final int slot;
        long tick=Long.MIN_VALUE;
        int accepted;
        Receiver(ItemStack item,int slot){this.item=item;this.slot=slot;}
        IEnergyStorage energy(){return item.getCapability(ForgeCapabilities.ENERGY).orElse(null);}
        int room(long now,int rate){
            if(now!=tick){tick=now;accepted=0;}
            var energy=energy();
            return energy==null?0:Math.min(rate-accepted,Math.max(0,energy.getMaxEnergyStored()-energy.getEnergyStored()));
        }
        int send(int amount){
            var energy=energy();
            int sent=energy==null?0:energy.receiveEnergy(amount,false);
            accepted+=sent;
            return sent;
        }
    }
    void inventoryChanged(GunCabinetEntity owner){
        dirty=true;
        // 被取走的实物不能被一个已经断电的柜子长期引用。
        receivers.removeIf(r->r.slot>=owner.items().getContainerSize() || owner.items().getItem(r.slot)!=r.item);
    }
    private void refresh(GunCabinetEntity owner){
        int b=PortalGunTier.PROTOTYPE.defaultEnergyCapacity(),g=PortalGunTier.RICK.defaultEnergyCapacity(),
                y=PortalGunTier.EVIL_MORTY.defaultEnergyCapacity();
        if(!dirty && b==blue && g==green && y==yellow)return;
        dirty=false;
        blue=b;green=g;yellow=y;
        var old=new IdentityHashMap<ItemStack,Receiver>();
        for(var receiver:receivers)old.put(receiver.item,receiver);
        receivers.clear();
        for(int i=0;i<owner.items().getContainerSize();i++){
            var item=owner.items().getItem(i);
            if(item.getItem() instanceof PortalGunItem){
                var previous=old.get(item);
                receivers.add(previous==null?new Receiver(item,i):previous);
            }
        }
    }

    public static int deliver(ServerLevel level,BlockPos target,BlockState state,Direction input,int offered){
        if(offered<=0 || state.getValue(FACING)==input)return 0;
        var lower=state.getValue(HALF)==DoubleBlockHalf.UPPER?target.below():target;
        var group=CabinetGroup.find(level,lower,state);
        if(group==null)return 0;
        long now=level.getGameTime();
        int rate=AetherCrystalGeneratorBlockEntity.outputRate();
        // 仅缓存库存变化时的枪引用。同组所有接触面共享单枪当刻上限，余数轮换，避免 1 FE 时尾格饿死。
        var active=new ArrayList<Receiver>();
        for(var member:group.members()){
            member.power.refresh(member);
            var pending=member.power.receivers.iterator();
            while(pending.hasNext()){
                var receiver=pending.next();
                var storage=receiver.energy();
                if(storage==null || storage.getEnergyStored()>=storage.getMaxEnergyStored())pending.remove();
                else if(receiver.room(now,rate)>0)active.add(receiver);
            }
        }
        if(active.isEmpty())return 0;
        var distributor=group.members()[0].power;
        int first=Math.floorMod(distributor.cursor,active.size());
        Collections.rotate(active,-first);
        int remaining=offered;
        while(remaining>0 && !active.isEmpty()){
            int before=remaining,share=remaining/active.size(),extra=remaining%active.size();
            distributor.cursor=first+extra;
            var it=active.iterator();
            while(it.hasNext() && remaining>0){
                var receiver=it.next();
                int room=receiver.room(now,rate);
                int request=Math.min(room,share+(extra>0?1:0));
                if(extra>0)extra--;
                int sent=request<=0?0:receiver.send(request);
                remaining-=sent;
                if(room<=sent || sent<request)it.remove();
            }
            if(before==remaining)break;
        }
        if(remaining<offered)for(var member:group.members()){
            for(var receiver:member.power.receivers)if(receiver.tick==now && receiver.accepted>0){
                member.setChanged();break;
            }
        }
        return offered-remaining;
    }
}
