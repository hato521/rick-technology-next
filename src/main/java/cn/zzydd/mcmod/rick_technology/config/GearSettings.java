package cn.zzydd.mcmod.rick_technology.config;

import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import cn.zzydd.mcmod.rick_technology.network.FacePalette;
import net.minecraft.server.level.ServerPlayer;
import java.util.*;

/** Personal fields cross servers with the client. Only connection-scoped, checked values live here. */
public final class GearSettings {
    public record Effective(int lifetimeTicks, int openTicks, int closeTicks, int transferUses) {}
    public record Style(FacePalette palette, float speed, int variation, boolean randomStart) {}
    private record Personal(int lifetime, int open, int close, int transfer, Map<PortalGunTier,Style> styles,
                            Map<PortalGunTier,Integer> randomRanges,
                            cn.zzydd.mcmod.rick_technology.api.GunScreenOptions.Personal display) {}
    private static final Map<UUID,Personal> PLAYERS = new HashMap<>();
    private static final Style AUTO = new Style(FacePalette.AUTO,1,1,false);
    private static final Personal FOLLOW = new Personal(0,0,0,0,Map.of(),Map.of(),cn.zzydd.mcmod.rick_technology.api.GunScreenOptions.Personal.DEFAULT);

    public static void accept(ServerPlayer p, Map<String,String> data) {
        var styles = new EnumMap<PortalGunTier,Style>(PortalGunTier.class);
        var randomRanges = new EnumMap<PortalGunTier,Integer>(PortalGunTier.class);
        for (var tier : PortalGunTier.values()) {
            String prefix=tier.name()+".";
            var colors=new FacePalette(rgb(data.get(prefix+"base")),rgb(data.get(prefix+"surface")),rgb(data.get(prefix+"highlight")));
            float speed;
            try { speed=Float.parseFloat(data.getOrDefault(prefix+"speed","1")); }
            catch (NumberFormatException ex) {speed=1;}
            styles.put(tier,new Style(colors, speed>=0.5f && speed<=2f?speed:1,
                    checked(data.get(prefix+"variation"),0,2,1), "1".equals(data.get(prefix+"random"))));
            randomRanges.put(tier,parseRandomRange(data.get(randomRangeField(tier))));
        }
        cn.zzydd.mcmod.rick_technology.portal.PortalPairService.personalLimits(p,
                pairLimit(data.get("bluePairs")), pairLimit(data.get("greenPairs")), pairLimit(data.get("yellowPairs")));
        PLAYERS.put(p.getUUID(),new Personal(checked(data.get("lifetime"),5,360,0),checked(data.get("open"),5,40,0),
                checked(data.get("close"),5,40,0),checked(data.get("transfer"),1,10000,0),Map.copyOf(styles),Map.copyOf(randomRanges),
                cn.zzydd.mcmod.rick_technology.api.GunScreenOptions.parse(data::get)));
    }

    public static String randomRangeField(PortalGunTier tier) { return tier.name()+".randomRange"; }

    public static int parseRandomRange(String value) { return checked(value,1,Integer.MAX_VALUE,0); }

    public static int randomRange(ServerPlayer player,PortalGunTier tier) {
        int server=ServerConfig.randomTargetRange(tier);
        int personal=PLAYERS.getOrDefault(player.getUUID(),FOLLOW).randomRanges.getOrDefault(tier,0);
        // Read the live server limit on each request, including after a config reload.
        return personal==0?server:server==0?personal:Math.min(server,personal);
    }

    public static cn.zzydd.mcmod.rick_technology.api.GunScreenOptions.Personal display(ServerPlayer player) {
        return PLAYERS.getOrDefault(player.getUUID(),FOLLOW).display();
    }
    private static int pairLimit(String raw) {
        return raw == null || raw.isBlank() ? 0 : ServerConfig.parsePortalPairLimit(raw);
    }
    private static int checked(String value,int min,int max,int fallback) {
        if (value==null || value.isEmpty()) return fallback;
        try { int result=Integer.parseInt(value); return result>=min && result<=max?result:fallback; }
        catch(NumberFormatException ex){return fallback;}
    }
    public static int rgb(String value) {
        return value!=null && value.matches("#[0-9a-fA-F]{6}")?Integer.parseInt(value.substring(1),16):-1;
    }
    public static Effective effective(ServerPlayer p) {
        var values=p==null?FOLLOW:PLAYERS.getOrDefault(p.getUUID(),FOLLOW);
        int open=values.open==0?ServerConfig.portalOpenTicks():values.open;
        int lifetime=values.lifetime==0?ServerConfig.maxPortalOpenTicks():values.lifetime*20;
        // Repair the combination only after each individual field has resolved against this server.
        if (lifetime<=open) lifetime=(open/20+1)*20;
        return new Effective(lifetime,open,values.close==0?ServerConfig.portalCloseTicks():values.close,
                values.transfer==0?ServerConfig.fluidTransferUses():values.transfer);
    }
    public static Style style(ServerPlayer p, PortalGunTier tier) {
        return p==null?AUTO:PLAYERS.getOrDefault(p.getUUID(),FOLLOW).styles.getOrDefault(tier,AUTO);
    }
    public static void logout(ServerPlayer p) { PLAYERS.remove(p.getUUID()); }
    public static boolean administrator(ServerPlayer p) {
        return p.hasPermissions(2) || p.server.isSingleplayerOwner(p.getGameProfile());
    }
    private GearSettings() {}
}
