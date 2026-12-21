package cn.zzydd.mcmod.rick_technology.api;

import cn.zzydd.mcmod.rick_technology.network.HeldGunDisplays;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.eventbus.api.Event;
import java.util.LinkedHashMap;
import java.util.Map;

/** Server-thread, read-only contributions for one actual held gun. Keys identify information,
 * so a changing reading can keep its place without counting as a new player operation. */
public final class GunDisplay extends Event {
    public enum Art { CLEAR, TEXT, ICON, SLEEP, UNAVAILABLE, NO_POWER, NO_FLUID, JAMMED, OVERHEATED,
        LOADING, PASS, WALL, DEPLOYED, COUNTDOWN, AIMED_COUNTDOWN, LOW_ICON, ACTION_COOLDOWN, OWNER_TIMER }
    public record Page(Art art, String first, String second, long clock, boolean status) {
        public Page(Art art,String first,String second,long clock) { this(art,first,second,clock,false); }
        public Page asStatus() { return new Page(art,first,second,clock,true); }
        public boolean acceptsInput() {
            return switch(art) {
                case TEXT -> !status;
                case SLEEP, ICON, LOW_ICON, ACTION_COOLDOWN, OWNER_TIMER -> true;
                default -> false;
            };
        }
        public static Page lowIcon(ResourceLocation texture) { return new Page(Art.LOW_ICON, texture.toString(), "", 0); }
        public static Page glyph(Art art) { return new Page(art, "", "", 0); }
        public static Page text(String line) { return value(line, ""); }
        public static Page value(String first, String second) { return new Page(Art.TEXT, first, second, 0); }
        public static Page icon(ResourceLocation texture) { return new Page(Art.ICON, texture.toString(), "", 0); }
        public static Page timed(Art art, long clock) { return new Page(art, "", "", clock); }
    }
    public final ServerPlayer player;
    public final ItemStack gun;
    public final InteractionHand hand;
    public final Map<ResourceLocation,Page> pages = new LinkedHashMap<>();
    public final Map<ResourceLocation,Page> background=new LinkedHashMap<>();
    private Page focusedTimer;
    private long sampleAt=Long.MAX_VALUE;
    /**
     * Server-side contribution for the holder only. The provider validates the current stack
     * and supplies its existing appearance UUID. Times are absolute ticks in the holder's level.
     * Focus wins over passive pages but yields to input, results, alerts and portal countdowns.
     * Otherwise the registered key participates in normal ranking and idle draws. First focus
     * wins, independent passive keys coexist. Re-evaluate at the next policy edge or expiry.
     */
    public void ownerTimer(ResourceLocation key,java.util.UUID identity,long deadline,long nextChange,boolean focus) {
        Page page=new Page(Art.OWNER_TIMER,key.toString(),identity.toString(),deadline);
        if (focus) {
            if (focusedTimer==null) focusedTimer=page;
        } else background.putIfAbsent(key,page);
        sampleAt=Math.min(sampleAt,Math.min(deadline,nextChange));
    }
    public Page focusedTimer() { return focusedTimer; }
    public long sampleAt() { return sampleAt; }
    public boolean overheated, panelOpen;
    /** Time-limited extension feedback below native warnings and portal countdowns. */
    public Page result;
    public long resultUntil;
    /** Held-input feedback for trackers. The holder can predict the same input locally. */
    public Page input;
    public long inputUntil;
    public static void refresh(ServerPlayer player, ItemStack gun) { HeldGunDisplays.refresh(player, gun); }
    public GunDisplay(ServerPlayer player, ItemStack gun, InteractionHand hand) {
        this.player=player;
        this.gun=gun;
        this.hand=hand;
    }
    /** Call only after positive credits are committed. Order breaks equal priorities if no changed page was visible. */
    public static void balancesChanged(ServerPlayer player,ItemStack gun,java.util.List<ResourceLocation> pages) {
        HeldGunDisplays.balancesChanged(player,gun,pages);
    }
    public static void operated(ServerPlayer player, ItemStack gun, ResourceLocation page) {
        HeldGunDisplays.operated(player,gun,page);
    }
}
