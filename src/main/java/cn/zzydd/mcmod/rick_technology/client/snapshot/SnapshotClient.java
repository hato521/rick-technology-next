package cn.zzydd.mcmod.rick_technology.client.snapshot;

import cn.zzydd.mcmod.rick_technology.Diagnostics;
import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import cn.zzydd.mcmod.rick_technology.network.ModNetworking;
import cn.zzydd.mcmod.rick_technology.network.SnapshotPackets.*;
import cn.zzydd.mcmod.rick_technology.snapshot.SnapshotImage;
import cn.zzydd.mcmod.rick_technology.client.peek.PortalPeekClient;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import javax.annotation.Nullable;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import static cn.zzydd.mcmod.rick_technology.network.SnapshotPackets.*;

@Mod.EventBusSubscriber(modid=RickPortalTechnology.MOD_ID,value=Dist.CLIENT)
public final class SnapshotClient {
    private static final int LIMIT=16;
    private static final Map<UUID,Exposure> captures=new LinkedHashMap<>();
    private static final Map<Key,Slot> slots=new LinkedHashMap<>(LIMIT,0.75f,true);
    private static final ThreadPoolExecutor decoder=new ThreadPoolExecutor(0,1,15,TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(LIMIT),task->{
                Thread thread=new Thread(task,"Rick snapshot decode");
                thread.setDaemon(true);return thread;
            });
    private static int ticks;

    private record Key(UUID id,int kind){}
    private static final class Slot {
        boolean waiting=true;
        int flags,used=ticks;
        final int requested=ticks;
        DynamicTexture texture;
        ResourceLocation name;
        void release(){
            if(texture==null)return;
            Minecraft.getInstance().getTextureManager().release(name);
            texture.close();
            texture=null;
        }
    }
    /** The capture may finish before or after the server accepts the save. Never
     * associate it with the top row of a refreshed list or the currently held gun. */
    private static final class Exposure implements java.util.function.Consumer<byte[]> {
        final UUID token;
        final int until;
        boolean accepted,done;
        byte[] jpeg;
        Exposure(UUID token,int ttl){
            this.token=token;
            until=ticks+ttl;
            captures.put(token,this);
            if(captures.size()>12)captures.remove(captures.keySet().iterator().next());
        }
        @Override public void accept(byte[] bytes){done=true;jpeg=bytes;sendIfReady();}
        void sendIfReady(){
            if(!accepted || !done || !captures.remove(token,this) || Minecraft.getInstance().getConnection()==null)return;
            if(jpeg==null || jpeg.length==0 || jpeg.length>MAX_BYTES){
                ModNetworking.channel().sendToServer(new Upload(token,0,0,new byte[0]));return;
            }
            for(int i=0;i<jpeg.length;i+=PART)
                ModNetworking.channel().sendToServer(new Upload(token,i,jpeg.length,
                        Arrays.copyOfRange(jpeg,i,Math.min(i+PART,jpeg.length))));
        }
    }
    public static UUID stageLocal(){
        var shot=new Exposure(UUID.randomUUID(),300);
        SceneCapture.current(shot);
        return shot.token;
    }
    /** A detached view can disappear before the round trip. Keep only this session's
     * pixels until the server confirms an actual outward peek by the owner. */
    public static void stagePeek(UUID session,ResourceLocation dimension,net.minecraft.world.phys.Vec3 eye,
                                 net.minecraft.world.phys.Vec3 outward){
        var shot=new Exposure(session,150);
        SceneCapture.peek(session,dimension,eye,outward,shot);
    }
    public static void shoot(Shot message){
        UUID id=message.token();
        switch(message.action()){
            case CANCEL -> {
                PortalPeekClient.skipPhoto(id);
                var shot = captures.remove(id);
                if (shot != null) SceneCapture.cancel(shot);
            }
            case ACCEPT -> {
                var shot=captures.get(id);
                if(shot!=null){shot.accepted=true;shot.sendIfReady();}
            }
            case CAPTURE,STAGE -> {
                var shot=new Exposure(id,message.action()==CAPTURE?300:2400);
                shot.accepted=message.action()==CAPTURE;
                if(message.arrivalPair()!=null)
                    SceneCapture.arrival(message.arrivalPair(),message.dimension(),message.pos(),message.look(),shot);
                else SceneCapture.at(message.dimension(),message.pos(),message.look(),shot);
            }
        }
    }

    public static @Nullable ResourceLocation texture(UUID id,int kind) {
        var key=new Key(id,kind);
        var slot=slots.get(key);
        if(slot==null && Minecraft.getInstance().getConnection()!=null){
            if(slots.size()>=LIMIT)slots.remove(slots.keySet().iterator().next()).release();
            slots.put(key,new Slot());
            ModNetworking.channel().sendToServer(new Query(id,kind));
            return null;
        }
        if(slot==null)return null;
        slot.used=ticks;
        return slot.name;
    }
    public static boolean loading(UUID id,int kind){
        var s=slots.get(new Key(id,kind));return s!=null && s.waiting;
    }
    private static int flags(UUID id){
        var s=slots.get(new Key(id,DESTINATION));
        if(s==null || s.waiting)s=slots.get(new Key(id,SOURCE));
        return s==null?0:s.flags;
    }
    public static boolean arrived(UUID id){return (flags(id)&ARRIVED)!=0;}
    public static boolean closed(UUID id){return (flags(id)&CLOSED)!=0;}
    public static boolean tracked(UUID id){return (flags(id)&TRACKED)!=0;}
    public static boolean evicted(UUID id){return (flags(id)&EVICTED)!=0;}

    public static void receive(Photo photo){
        if(photo.flags()==RESET_HISTORY){
            slots.entrySet().removeIf(entry->{
                if(entry.getKey().kind==POINT)return false;
                entry.getValue().release();
                return true;
            });
            return;
        }
        var key=new Key(photo.id(),photo.kind());
        var slot=slots.get(key);
        if(slot==null)return;
        if(photo.flags()==INVALIDATE){slots.remove(key);slot.release();return;}
        if(!slot.waiting)return;
        slot.flags=photo.flags();
        if(photo.jpeg().length==0){slot.waiting=false;return;}
        try {
            decoder.execute(()->{
                var image=decode(photo.jpeg());
                Minecraft.getInstance().execute(()->install(key,slot,image));
            });
        }catch(RejectedExecutionException busy){slots.remove(key);}
    }
    private static NativeImage decode(byte[] jpeg){
        return decode(jpeg,false);
    }
    /** 复用有界解码器，纸条不请求坐标照片，也不注册进可被刷新替换的收藏缓存。 */
    public static void notePhoto(byte[] jpeg,java.util.function.Consumer<NativeImage> accept) {
        try {
            decoder.execute(() -> {
                var image = decode(jpeg,true);
                if (image != null) Minecraft.getInstance().execute(() -> accept.accept(image));
            });
        } catch (RejectedExecutionException busy) {
            Diagnostics.debug("NOTE_DECODE_BUSY");
        }
    }
    private static NativeImage decode(byte[] jpeg,boolean small){
        try {
            var rgb=small ? SnapshotImage.decodeNote(jpeg) : SnapshotImage.decode(jpeg);
            if(rgb==null)return null;
            int w=rgb.getWidth(),h=rgb.getHeight();
            var rgba=new NativeImage(w,h,false);
            int[] pixels=rgb.getRGB(0,0,w,h,null,0,w);
            for(int i=0;i<pixels.length;i++){
                int c=pixels[i];
                rgba.setPixelRGBA(i%w,i/w,0xff000000|((c&255)<<16)|(c&0xff00)|((c>>16)&255));
            }
            return rgba;
        }catch(IOException|RuntimeException bad){Diagnostics.debug("SNAPSHOT_DECODE rejected size={}",jpeg.length);return null;}
    }
    private static void install(Key key,Slot original,@Nullable NativeImage image){
        if(slots.get(key)!=original || !original.waiting){
            if(image!=null)image.close();
            return;
        }
        original.waiting=false;
        if(image==null)return;
        original.texture=new DynamicTexture(image);
        original.name=new ResourceLocation(RickPortalTechnology.MOD_ID,"snapshot/"+key.id+"_"+key.kind);
        Minecraft.getInstance().getTextureManager().register(original.name,original.texture);
    }

    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event){
        if(event.phase!=TickEvent.Phase.END)return;
        ticks++;
        SceneCapture.tick();
        if(ticks%20!=0)return;
        captures.values().removeIf(s->s.until-ticks<=0);
        slots.values().removeIf(s->{
            if(ticks-s.used<600 && (!s.waiting || ticks-s.requested<100))return false;
            s.release();return true;
        });
    }
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event){
        captures.clear();
        SceneCapture.clear();
        slots.values().forEach(Slot::release);
        slots.clear();
        decoder.getQueue().clear();
    }
    private SnapshotClient(){}
}
