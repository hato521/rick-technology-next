package cn.zzydd.mcmod.rick_technology.network;

import cn.zzydd.mcmod.rick_technology.Diagnostics;
import cn.zzydd.mcmod.rick_technology.api.*;
import cn.zzydd.mcmod.rick_technology.api.GunDisplay.*;
import cn.zzydd.mcmod.rick_technology.api.PortalLifecycle.*;
import cn.zzydd.mcmod.rick_technology.item.gun.*;
import cn.zzydd.mcmod.rick_technology.menu.PortalGunMenu;
import cn.zzydd.mcmod.rick_technology.portal.*;
import cn.zzydd.mcmod.rick_technology.util.EnergyFormat;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;
import java.util.*;

/** Server game thread only. A portal request identifies its pair and originating stack.
 * Hand.observer is always a public page, including when a watcher starts tracking late. */
@Mod.EventBusSubscriber(modid="rick_technology")
public final class HeldGunDisplays {
    private static final ResourceLocation LIQ=GunScreenOptions.FLUID, FE=GunScreenOptions.ENERGY;
    private static final Map<ServerPlayer,Owner> OWNERS=new WeakHashMap<>();
    private static final class Owner {
        final Hand[] hands={new Hand(),new Hand()};
        Shot shot;
        UUID aimedPair;
        int interferenceNoticeTick = -1;
    }
    private record Shot(UUID pair, ItemStack gun, Page page, long until) {}
    private static final class Hand {
        final DisplayRotation rotation=new DisplayRotation();
        ItemStack gun=ItemStack.EMPTY;
        UUID deployed;
        int slot=-1, equipChoice;
        ScreenBlock block=ScreenBlock.READY, reply=ScreenBlock.READY;
        long replyUntil;
        GunDisplay readings;
        GunScreenPacket sent, observer;
        Object world;
        void bind(ItemStack stack,int index,long now) {
            if (gun==stack && slot==index) return;
            gun=stack; slot=index; readings=null; replyUntil=0; sent=null; observer=null; deployed=null;
            if (!stack.isEmpty()) equipChoice=(equipChoice+1)%16;
            rotation.equip(now);
        }
    }
    static boolean green(ItemStack gun) {
        return gun.getItem() instanceof PortalGunItem item && item.tier()==PortalGunTier.RICK;
    }
    private static long time(ServerPlayer p) { return p.serverLevel().getGameTime(); }
    private static Hand held(ServerPlayer p,ItemStack gun) {
        if (!green(gun)) return null;
        for (var side:InteractionHand.values()) if (p.getItemInHand(side)==gun) {
            Hand hand=OWNERS.computeIfAbsent(p,k->new Owner()).hands[side.ordinal()];
            hand.bind(gun,side==InteractionHand.MAIN_HAND?p.getInventory().selected:40,time(p));
            if (hand.world!=p.level()) {
                hand.world=p.level(); hand.sent=null; hand.observer=null; hand.readings=null;
                hand.rotation.equip(time(p));
            }
            return hand;
        }
        return null;
    }
    public static void refresh(ServerPlayer player,ItemStack gun) {
        var hand=held(player,gun);
        if (hand!=null) hand.readings=null;
    }
    public static void operated(ServerPlayer player,ItemStack gun,ResourceLocation key) {
        var hand=held(player,gun);
        if (hand!=null) {
            hand.rotation.operate(key,time(player));
            hand.readings=null;
        }
    }
    public static void balancesChanged(ServerPlayer player,ItemStack gun,List<ResourceLocation> changed) {
        var hand=held(player,gun);
        if (hand==null || changed.isEmpty()) return;
        hand.rotation.balances(changed,cn.zzydd.mcmod.rick_technology.config.GearSettings.display(player),time(player));
        hand.readings=null;
        Diagnostics.debug("GUN_SCREEN_BALANCE_WAKE player={} pages={}",player.getUUID(),changed);
    }
    @SubscribeEvent public static void liquid(PortalFluidTransferEvent event) {
        operated(event.player,event.gun,LIQ);
    }
    static void reject(ServerPlayer p,ItemStack gun,ScreenBlock reason) {
        var hand=held(p,gun);
        if (hand==null) return;
        long now=time(p);
        if (hand.replyUntil<=now || reason.ordinal()>=hand.reply.ordinal()) {
            hand.reply=reason;
            hand.replyUntil=now+20;
        }
    }
    public static void waiting(Requested request) {
        if (!green(request.stack)) return;
        var owner=OWNERS.computeIfAbsent(request.player,k->new Owner());
        owner.shot=new Shot(request.id,request.stack,Page.timed(Art.LOADING,time(request.player)),Long.MAX_VALUE);
    }
    public static void committed(Requested request,PortalEntity source,ResourceLocation icon) {
        var owner=OWNERS.get(request.player);
        if (!green(request.stack) && icon==null && owner==null) return;
        owner=OWNERS.computeIfAbsent(request.player,k->new Owner());
        long now=time(request.player);
        Page page=icon==null ? Page.timed(source.transmissionEnabled()?Art.PASS:Art.WALL,now)
                : new Page(Art.DEPLOYED,icon.toString(),"",now);
        if (green(request.stack)) {
            owner.shot=new Shot(request.id,request.stack,page,now+(icon==null?22:10));
            var hand=held(request.player,request.stack);
            if (hand!=null) {
                hand.deployed=request.id;
                if(hand.reply==ScreenBlock.JAMMED) hand.replyUntil=0;
            }
        }
        Diagnostics.debug("GUN_SCREEN_DEPLOY pair={} result={}",request.id,page.art());
    }
    static void aimed(ServerPlayer player,UUID pair) {
        if (!green(player.getMainHandItem()) && !green(player.getOffhandItem())) pair=null;
        var owner=OWNERS.get(player);
        if (owner==null && pair==null) return;
        OWNERS.computeIfAbsent(player,k->new Owner()).aimedPair=pair;
    }
    public static void closed(ServerPlayer p,UUID pair) {
        closed(p,pair,false);
    }
    // A powered emitter can interrupt a previously accepted pair. Never replay the fire result
    // or change its receipt. Only a matching original hand may replace its success display.
    public static void closed(ServerPlayer p,UUID pair,boolean interference) {
        if (p==null) return;
        var owner=interference?OWNERS.computeIfAbsent(p,k->new Owner()):OWNERS.get(p);
        if (owner==null) return;
        if (interference && owner.interferenceNoticeTick!=p.server.getTickCount()) {
            owner.interferenceNoticeTick=p.server.getTickCount();
            interferenceNotice(p);
        }
        if (pair.equals(owner.aimedPair)) owner.aimedPair=null;
        ItemStack affected=ItemStack.EMPTY;
        if (owner.shot!=null && owner.shot.pair().equals(pair)) {
            affected=owner.shot.gun();
            owner.shot=null;
        }
        for (var hand:owner.hands) if (pair.equals(hand.deployed)) {
            hand.deployed=null;
            affected=hand.gun;
        }
        if (interference && !affected.isEmpty()) reject(p,affected,ScreenBlock.JAMMED);
    }
    static void interferenceNotice(ServerPlayer player) {
        player.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                "message.rick_technology.interference_blocked"),true);
    }
    @SubscribeEvent public static void track(PlayerEvent.StartTracking event) {
        if (!(event.getEntity() instanceof ServerPlayer watcher) || !(event.getTarget() instanceof ServerPlayer target)) return;
        var state=OWNERS.get(target);
        if (state!=null) for (var hand:state.hands) if (hand.observer!=null)
            ModNetworking.channel().send(PacketDistributor.PLAYER.with(()->watcher),hand.observer);
    }
    @SubscribeEvent public static void clone(PlayerEvent.Clone event) {
        // A respawn replaces the player without a logout. The old hand snapshots refer to the old player.
        if (event.getOriginal() instanceof ServerPlayer original) OWNERS.remove(original);
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) OWNERS.remove(p);
    }
    public static void afterPortalTick(MinecraftServer server) {
        for (ServerPlayer p:server.getPlayerList().getPlayers()) {
            Owner owner=OWNERS.get(p);
            boolean holding=green(p.getMainHandItem()) || green(p.getOffhandItem());
            if (!holding && owner==null) continue;
            if (owner==null) owner=OWNERS.computeIfAbsent(p,k->new Owner());
            long now=time(p);
            if (owner.shot!=null && now>=owner.shot.until()) owner.shot=null;
            Shot shot=owner.shot;
            if (!holding) owner.aimedPair=null;
            int aimed=owner.aimedPair==null?0:PortalPairService.aimedLifetime(p,owner.aimedPair);
            int remaining=holding?PortalPairService.remainingLifetime(p):0;
            for (var side:InteractionHand.values()) {
                var hand=owner.hands[side.ordinal()];
                var gun=p.getItemInHand(side);
                if (!green(gun)) {
                    if (hand.gun!=ItemStack.EMPTY) {
                        hand.bind(ItemStack.EMPTY,-1,now);
                        publish(p,side,hand,Page.glyph(Art.CLEAR),0,false);
                        hand.sent=null;
                    }
                    continue;
                }
                hand.bind(gun,side==InteractionHand.MAIN_HAND?p.getInventory().selected:40,now);
                if (hand.world!=p.level()) {
                    hand.world=p.level(); hand.sent=null; hand.observer=null; hand.readings=null;
                    hand.rotation.equip(now);
                }
                if (hand.readings==null || (p.tickCount&3)==0 || now>=hand.readings.sampleAt()) sample(p,side,hand);
                Page override=override(p,hand,shot,remaining,now);
                Page page=override!=null?override:hand.rotation.select(hand.readings.pages,now,
                        cn.zzydd.mcmod.rick_technology.config.GearSettings.display(p));
                publish(p,side,hand,page,aimed==0?0:now+aimed,override==null);
            }
        }
    }
    private static void sample(ServerPlayer p,InteractionHand side,Hand hand) {
        hand.block=GunScreenPacket.blocker(p,hand.gun);
        var status=new GunDisplay(p,hand.gun,side);
        MinecraftForge.EVENT_BUS.post(status);
        var account=PortalFluidBilling.account(hand.gun);
        int fluid=account==null?PortalGunData.fluid(hand.gun):account.ordinaryFluid();
        status.pages.put(LIQ,Page.value("LIQ",Integer.toString(Math.max(0,fluid))));
        status.pages.put(FE,Page.value("FE",EnergyFormat.compact(Math.max(0,PortalGunData.energy(hand.gun))).replace(" ","")));
        status.pages.putAll(status.background);
        hand.readings=status;
    }
    private static Page override(ServerPlayer p,Hand hand,Shot shot,int remaining,long now) {
        var status=hand.readings;
        Page override=null;
        if (now<hand.replyUntil && hand.reply==ScreenBlock.JAMMED)
            override=Page.glyph(status.overheated?Art.OVERHEATED:Art.JAMMED);
        else if (shot!=null && shot.gun()==hand.gun && now<shot.until()) override=shot.page();
        else if (remaining>0 && remaining<=100) override=Page.timed(Art.COUNTDOWN,now+remaining);
        else if (status.overheated) override=Page.glyph(Art.OVERHEATED);
        else {
            var reason=hand.block;
            if (now<hand.replyUntil && hand.reply.ordinal()>reason.ordinal()) reason=hand.reply;
            if (reason!=ScreenBlock.READY) override=Page.glyph(switch(reason) {
                case ACTION_COOLDOWN -> Art.ACTION_COOLDOWN;
                case JAMMED -> Art.JAMMED;
                case NO_FLUID -> Art.NO_FLUID;
                case NO_POWER -> Art.NO_POWER;
                default -> Art.UNAVAILABLE;
            });
        }
        if ((override == null || override.art() == Art.ACTION_COOLDOWN)
                && status.result != null && now < status.resultUntil) return status.result.asStatus();
        if (override!=null && override.art()==Art.ACTION_COOLDOWN) {
            Page selected=hand.rotation.select(status.pages,now,cn.zzydd.mcmod.rick_technology.config.GearSettings.display(p));
            return selected.acceptsInput()?override:selected;
        }
        if (override!=null) {
            hand.rotation.cover(now);
            return override;
        }
        if (p.containerMenu instanceof PortalGunMenu || status.panelOpen) hand.rotation.wake(now);
        return null;
    }
    private static void publish(ServerPlayer p,InteractionHand side,Hand hand,Page page,long aimedDeadline,boolean passive) {
        // Keep the ordinary selection running under a private timer. Never cache its key,
        // deadline or gun identity in the tracker packet, even for a passive/idle selection.
        var readings=hand.readings;
        boolean input=readings!=null && readings.input!=null && time(p)<readings.inputUntil;
        Page holder=passive && readings.focusedTimer()!=null?readings.focusedTimer():page;
        if (input && holder.art()==Art.OWNER_TIMER) holder=readings.input;
        if (page.art()==Art.OWNER_TIMER) page=readings.pages.get(LIQ);
        if (hand.sent==null || !hand.sent.page().equals(holder)) {
            hand.sent=new GunScreenPacket(p.getUUID(),p.getId(),side,hand.slot,hand.equipChoice,holder);
            ModNetworking.channel().send(PacketDistributor.PLAYER.with(()->p),hand.sent);
        }
        var visible=aimedDeadline>0?Page.timed(Art.AIMED_COUNTDOWN,aimedDeadline):page;
        if (aimedDeadline==0 && input && visible.acceptsInput()) visible=readings.input;
        if (hand.observer!=null && hand.observer.page().equals(visible)) return;
        hand.observer=visible==holder?hand.sent:new GunScreenPacket(p.getUUID(),p.getId(),side,hand.slot,hand.equipChoice,visible);
        ModNetworking.channel().send(PacketDistributor.TRACKING_ENTITY.with(()->p),hand.observer);
    }
    private HeldGunDisplays() {}
}
