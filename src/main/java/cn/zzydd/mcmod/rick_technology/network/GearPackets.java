package cn.zzydd.mcmod.rick_technology.network;

import cn.zzydd.mcmod.rick_technology.Diagnostics;
import cn.zzydd.mcmod.rick_technology.config.*;
import cn.zzydd.mcmod.rick_technology.client.screen.GearPreferences;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.*;
import net.minecraftforge.network.simple.SimpleChannel;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.*;
import java.util.function.Supplier;

@Mod.EventBusSubscriber(modid="rick_technology")
public final class GearPackets {
    public record Update(int request,Map<String,String> settings,String damage) {}
    public record Result(int request,boolean admin,String error) {}
    public record TargetAck(int menu,int sequence,cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData.Target target,int distance) {}
    private static final Map<UUID,Boolean> RIGHTS=new HashMap<>();

    public static int register(SimpleChannel channel,int id) {
        channel.registerMessage(id++,Update.class,GearPackets::write,GearPackets::read,GearPackets::update,Optional.of(NetworkDirection.PLAY_TO_SERVER));
        channel.registerMessage(id++,Result.class,(v,b)->{b.writeInt(v.request);b.writeBoolean(v.admin);b.writeUtf(v.error,160);},
                b->new Result(b.readInt(),b.readBoolean(),b.readUtf(160)),GearPackets::result,Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        channel.registerMessage(id++,TargetAck.class,(a,b)->{
            b.writeVarInt(a.menu);b.writeVarInt(a.sequence);b.writeInt(a.target.x());b.writeInt(a.target.y());b.writeInt(a.target.z());
            b.writeResourceLocation(a.target.dimension());b.writeBoolean(a.target.horizontal());b.writeVarInt(a.distance);
        },b->new TargetAck(b.readVarInt(),b.readVarInt(),new cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData.Target(
                b.readInt(),b.readInt(),b.readInt(),b.readResourceLocation(),b.readBoolean()),b.readVarInt()),
                GearPackets::receivedTarget,Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        return id;
    }
    static void acknowledge(ServerPlayer p,SetPortalTargetPayload msg){
        var target=cn.zzydd.mcmod.rick_technology.waypoint.PlayerPortalTarget.target(p,p.getItemInHand(msg.hand()),p.level().dimension().location());
        var receipt=new TargetAck(msg.menuId(),msg.sequence(),target,cn.zzydd.mcmod.rick_technology.waypoint.PlayerPortalTarget.distance(p));
        ModNetworking.channel().send(PacketDistributor.PLAYER.with(()->p),receipt);
    }
    private static void receivedTarget(TargetAck receipt,Supplier<NetworkEvent.Context> supplied){
        var ctx=supplied.get();
        ctx.enqueueWork(()->cn.zzydd.mcmod.rick_technology.client.screen.PortalGunScreen.acknowledge(receipt));
        ctx.setPacketHandled(true);
    }
    private static void write(Update v,FriendlyByteBuf b) {
        b.writeInt(v.request); b.writeVarInt(v.settings.size());
        v.settings.forEach((k,s)->{b.writeUtf(k,96);b.writeUtf(s,24);}); b.writeUtf(v.damage,12);
    }
    private static Update read(FriendlyByteBuf b) {
        int request=b.readInt(),size=b.readVarInt();
        if(size<0 || size>128) throw new IllegalArgumentException("Gear field count");
        var fields=new HashMap<String,String>();
        for(int i=0;i<size;i++) fields.put(b.readUtf(96),b.readUtf(24));
        return new Update(request,Map.copyOf(fields),b.readUtf(12));
    }
    private static void update(Update v,Supplier<NetworkEvent.Context> supplier) {
        var ctx=supplier.get();
        ctx.enqueueWork(()->{
            ServerPlayer p=ctx.getSender();
            if(p==null)return;
            boolean admin=GearSettings.administrator(p);
            String error="";
            if(!v.damage.isEmpty()){
                if(!admin) error="需要管理员权限";
                else try {ServerConfig.setClosingDamage(PortalClosingDamageMode.valueOf(v.damage),p.server);}
                catch(IllegalArgumentException ex){error="普通门关门伤害的档位无效";}
            }
            if(error.isEmpty()) {
                GearSettings.accept(p,v.settings);
                Diagnostics.debug("GEAR_PREFERENCES player={} changedDamage={}",p.getUUID(),!v.damage.isEmpty());
            }
            send(p,new Result(v.request,admin,error));
        });ctx.setPacketHandled(true);
    }
    private static void result(Result v,Supplier<NetworkEvent.Context> supplier) {
        var ctx=supplier.get();ctx.enqueueWork(()->GearPreferences.result(v));ctx.setPacketHandled(true);
    }
    private static void send(ServerPlayer p,Result r){
        ModNetworking.channel().send(PacketDistributor.PLAYER.with(()->p),r);
    }
    @SubscribeEvent public static void permission(TickEvent.PlayerTickEvent e){
        if(e.phase!=TickEvent.Phase.END || !(e.player instanceof ServerPlayer p) || p.tickCount%20!=0)return;
        boolean admin=GearSettings.administrator(p);
        if(!Objects.equals(RIGHTS.put(p.getUUID(),admin),admin))send(p,new Result(0,admin,""));
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent e) {
        if(e.getEntity() instanceof ServerPlayer p){RIGHTS.remove(p.getUUID());GearSettings.logout(p);}
    }
    private GearPackets(){}
}
