package cn.zzydd.mcmod.rick_technology.client.screen;

import cn.zzydd.mcmod.rick_technology.Diagnostics;
import cn.zzydd.mcmod.rick_technology.config.PortalVisualConfig;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import cn.zzydd.mcmod.rick_technology.network.*;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLPaths;
import java.util.*;
import java.util.function.Consumer;
import java.nio.file.*;
import java.io.*;

@Mod.EventBusSubscriber(modid="rick_technology",value=Dist.CLIENT)
public final class GearPreferences {
    private static final Properties local=new Properties();
    private static UUID account;
    private static Object connection;
    private static boolean admin;
    private static int visualQuality=3,visualTransit=-1;
    private static cn.zzydd.mcmod.rick_technology.network.FacePalette legacyPalette;
    private static int sequence;
    private static Consumer<String> pending;
    private static Path file(UUID id){return FMLPaths.CONFIGDIR.get().resolve("rick_technology/players/"+id+".properties");}
    private static void load(){
        UUID id=Minecraft.getInstance().getUser().getGameProfile().getId();
        if(id==null || id.equals(account))return;
        account=id; local.clear();
        Path path=file(id);
        try {
            if (Files.notExists(path)) createProfile(path);
            try (var reader=Files.newBufferedReader(path)) { local.load(reader); }
        } catch(IOException|IllegalArgumentException ex){Diagnostics.error("Cannot load player settings",ex);}
        refreshVisuals();
    }
    // Screen preferences are file-editable on a fresh account, before the first gear save.
    private static void createProfile(Path path) throws IOException {
        var defaults=new Properties();
        for (var setting:cn.zzydd.mcmod.rick_technology.api.GunScreenOptions.settings())
            defaults.setProperty(setting.field(),"1");
        defaults.setProperty(cn.zzydd.mcmod.rick_technology.api.GunScreenOptions.faceField(0),"");
        Files.createDirectories(path.getParent());
        try (var writer=Files.newBufferedWriter(path,StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE)) {
            defaults.store(writer,"Gun screen: 0 = lower, 1 = standard, 2 = higher. Custom faces: screen.face.0 through screen.face.15.");
        } catch (FileAlreadyExistsException existing) {
            // Another client using this profile created it between the existence check and open.
        }
    }
    public static String read(String key,String fallback){load();return local.getProperty(key,fallback);}
    public static void write(Map<String,String> changes){
        load();
        if(changes.isEmpty())return;
        var next=new Properties(); next.putAll(local);next.putAll(changes);
        Path target=file(account),temp=target.resolveSibling(target.getFileName()+".tmp");
        try{
            Files.createDirectories(target.getParent());
            try(var w=Files.newBufferedWriter(temp)){next.store(w,"Rick Technology");}
            try{Files.move(temp,target,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
            catch(AtomicMoveNotSupportedException ex){Files.move(temp,target,StandardCopyOption.REPLACE_EXISTING);}
            local.clear();local.putAll(next);
            refreshVisuals();
        }catch(IOException ex){throw new UncheckedIOException(ex);}
    }
    private static int choice(String key,int max,int fallback){
        try{int i=Integer.parseInt(read(key,""+fallback));return i>=0 && i<=max?i:fallback;}
        catch(NumberFormatException ex){return fallback;}
    }
    static final String AUTO_SETTINGS="autoSettings";
    static boolean autoSettings(){return choice(AUTO_SETTINGS,1,0)==1;}
    public static boolean autoSave(){return choice("auto",1,0)==1;}
    private static void refreshVisuals(){
        visualQuality=choice("quality",3,3);visualTransit=choice("transit",3,-1);
        ConsoleAppearance.refresh();
    }
    public static int quality(){return visualQuality;}
    public static int transit(){
        return visualTransit>=0?visualTransit:switch(PortalVisualConfig.mode()){case FULL->2;case SOFT->1;case OFF->0;};
    }
    public static boolean administrator(){return admin;}
    static String color(PortalGunTier tier,int layer){
        String key=new String[]{"base","surface","highlight"}[layer];
        int rgb=tier==PortalGunTier.RICK?PortalVisualConfig.palette().colors()[layer]:-1;
        String fallback=rgb<0?"AUTO":String.format(Locale.ROOT,"#%06X",rgb);
        return read(tier.name()+"."+key,fallback);
    }
    private static Map<String,String> uploaded(Map<String,String> edits){
        var data=new LinkedHashMap<String,String>();
        for(String key:List.of("lifetime","open","close","transfer","bluePairs","greenPairs","yellowPairs"))
            data.put(key,read(key,""));
        for(var tier:PortalGunTier.values()){
            var prefix=tier.name()+".";
            data.put(prefix+"base",color(tier,0));data.put(prefix+"surface",color(tier,1));data.put(prefix+"highlight",color(tier,2));
            data.put(prefix+"speed",read(prefix+"speed","1")); data.put(prefix+"variation",read(prefix+"variation","1"));data.put(prefix+"random",read(prefix+"random","0"));
            String randomRange=cn.zzydd.mcmod.rick_technology.config.GearSettings.randomRangeField(tier);
            data.put(randomRange,read(randomRange,""));
        }
        for (var setting:cn.zzydd.mcmod.rick_technology.api.GunScreenOptions.settings())
            data.put(setting.field(),read(setting.field(),"1"));
        for (int i=0;i<cn.zzydd.mcmod.rick_technology.api.GunScreenOptions.FACE_SLOTS;i++) {
            String field=cn.zzydd.mcmod.rick_technology.api.GunScreenOptions.faceField(i);
            data.put(field,read(field,""));
        }
        data.replaceAll((k,v)->{
            String value=edits.getOrDefault(k,v);
            // A malformed local entry follows the server/default and cannot exceed the packet field bound.
            return value.length()<=24?value:"";
        });
        return Map.copyOf(data);
    }
    static void save(Map<String,String> changes,Consumer<String> reply){
        if(ConsoleAppearance.localOnly(changes,reply))return;
        if(pending!=null){reply.accept("正在等待服务器");return;}
        var edits=new LinkedHashMap<>(changes);
        String damage=edits.remove("damage");
        String close=edits.remove(PortalVisualConfig.CLOSE_MODE_KEY);
        String gesture=edits.remove(PortalVisualConfig.CLOSE_GESTURE_KEY);
        String outline=edits.remove(PortalVisualConfig.OUTLINE_MODE_KEY);
        String sound=edits.remove(cn.zzydd.mcmod.rick_technology.config.SoundPhysicsCompatibility.KEY);
        Consumer<String> save=error->{
            if(error.isEmpty())try{
                write(edits);
                if(sound!=null) PortalVisualConfig.saveSoundPhysics("1".equals(sound));
                PortalVisualConfig.saveControls(close==null?null:PortalVisualConfig.CloseMode.values()[Integer.parseInt(close)],
                        gesture==null?null:PortalVisualConfig.CloseGesture.values()[Integer.parseInt(gesture)],
                        outline==null?null:PortalVisualConfig.OutlineMode.values()[Integer.parseInt(outline)]);
            }
            catch(UncheckedIOException ex){Diagnostics.error("Cannot save player gear settings",ex);error="本机设置保存失败";}
            reply.accept(error);
        };
        if(edits.isEmpty() && damage==null){save.accept("");return;}
        pending=save;
        ModNetworking.channel().sendToServer(new GearPackets.Update(++sequence,uploaded(edits),damage==null?"":new String[]{"OFF","NORMAL","MAX"}[Integer.parseInt(damage)]));
    }
    public static void result(GearPackets.Result result){
        admin=result.admin();
        if(result.request()==sequence && pending!=null){var callback=pending;pending=null;callback.accept(result.error());}
    }
    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event){
        if(event.phase!=TickEvent.Phase.END)return;
        var mc=Minecraft.getInstance();var current=mc.player==null?null:mc.getConnection();
        var palette=PortalVisualConfig.palette();
        if(current==connection){
            if(current!=null && !palette.equals(legacyPalette)){
                legacyPalette=palette;
                ModNetworking.channel().sendToServer(new GearPackets.Update(0,uploaded(Map.of()),""));
            }
            return;
        }
        connection=current;admin=false;pending=null;
        legacyPalette=palette;
        if(current!=null) ModNetworking.channel().sendToServer(new GearPackets.Update(++sequence,uploaded(Map.of()),""));
    }
    private GearPreferences(){}
}
