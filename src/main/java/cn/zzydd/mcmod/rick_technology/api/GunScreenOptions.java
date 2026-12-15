package cn.zzydd.mcmod.rick_technology.api;

import net.minecraft.resources.ResourceLocation;
import java.util.*;
import java.util.function.Function;

/** Stable page keys are registered by their owning mod during common setup. Only display
 * preferences cross the connection. Whether a reading exists is decided by the mod providing it. */
public final class GunScreenOptions {
    public static final ResourceLocation FLUID=new ResourceLocation("rick_technology","fluid");
    public static final ResourceLocation ENERGY=new ResourceLocation("rick_technology","energy");
    public static final int FACE_SLOTS=16, FACE_LENGTH=24, STANDARD=1;
    public record Setting(ResourceLocation page,String label,int idleWeight) {
        public Setting(ResourceLocation page,String label) { this(page,label,1); }
        public String field() { return "screen."+page; }
    }
    private static final Map<ResourceLocation,Setting> REGISTERED=new LinkedHashMap<>();
    static {
        register(FLUID,"LIQ · 传送液",2);
        register(ENERGY,"FE · 电量");
    }
    public static void register(ResourceLocation page,String label) { register(page,label,1); }
    public static synchronized void register(ResourceLocation page,String label,int idleWeight) {
        if (idleWeight<1) throw new IllegalArgumentException("Idle weight must be positive");
        if (page.toString().length()>88 || REGISTERED.size()>=64) throw new IllegalArgumentException("Gun screen setting limit");
        if (REGISTERED.putIfAbsent(page,new Setting(page,Objects.requireNonNull(label),idleWeight))!=null)
            throw new IllegalArgumentException("Duplicate gun screen key "+page);
    }
    public static synchronized int idleWeight(ResourceLocation key) {
        Setting setting=REGISTERED.get(key);
        return setting==null?1:setting.idleWeight();
    }
    public static synchronized List<Setting> settings() { return List.copyOf(REGISTERED.values()); }
    public static String faceField(int index) { return "screen.face."+index; }
    public static boolean validFace(String value) {
        return value!=null && value.length()<=FACE_LENGTH && value.codePoints().allMatch(c->
                !Character.isISOControl(c) && c!='§' && Character.getType(c)!=Character.FORMAT &&
                Character.getType(c)!=Character.SURROGATE && c!=0x2028 && c!=0x2029);
    }
    public static int rank(String value) {
        return "0".equals(value)?0:"2".equals(value)?2:STANDARD;
    }
    public record Personal(Map<ResourceLocation,Integer> ranks,List<GunDisplay.Page> faces) {
        public static final Personal DEFAULT=new Personal(Map.of(),List.of());
        public Personal { ranks=Map.copyOf(ranks); faces=List.copyOf(faces); }
        public int rank(ResourceLocation key) { return ranks.getOrDefault(key,STANDARD); }
    }
    public static Personal parse(Function<String,String> source) {
        var ranks=new HashMap<ResourceLocation,Integer>();
        for (var setting:settings()) {
            int value=rank(source.apply(setting.field()));
            if (value!=STANDARD) ranks.put(setting.page(),value);
        }
        var faces=new LinkedHashSet<GunDisplay.Page>();
        for (int i=0;i<FACE_SLOTS;i++) {
            String face=source.apply(faceField(i));
            if (validFace(face) && !face.isBlank()) faces.add(GunDisplay.Page.text(face.strip()));
        }
        return ranks.isEmpty() && faces.isEmpty()?Personal.DEFAULT:new Personal(ranks,List.copyOf(faces));
    }
    private GunScreenOptions() {}
}
