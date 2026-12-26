package cn.zzydd.mcmod.rick_technology.testing;

import cn.zzydd.mcmod.rick_technology.api.*;
import cn.zzydd.mcmod.rick_technology.api.PortalFire.Reason;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import cn.zzydd.mcmod.rick_technology.network.*;
import cn.zzydd.mcmod.rick_technology.portal.PortalPairService;
import cn.zzydd.mcmod.rick_technology.portal.PortalPairService.OpenResult;
import cn.zzydd.mcmod.rick_technology.registry.ModItems;
import cn.zzydd.mcmod.rick_technology.waypoint.PlayerPortalTarget;
import cn.zzydd.mcmod.rick_technology.waypoint.PortalWaypointStore;
import com.mojang.authlib.GameProfile;
import net.minecraft.commands.CommandRuntimeException;
import net.minecraft.network.*;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.*;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.*;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/** Compile separately as a test mod. Fresh flat dedicated server, -Drick.test.fire=true.
 * Use the production fire handler and a controlled provider, not a mock settlement. */
@Mod("portal_fire_probe")
public final class PortalFireProbe {
    private static final ResourceLocation COLD = new ResourceLocation("portal_fire_probe","hold");
    private static final InteractionHand HAND = InteractionHand.MAIN_HAND;
    private static final PortalGunTier TIER = PortalGunTier.RICK;
    private static final String PREFIX = "message.rick_technology.";
    private static final FirePortalPayload FIRE = new FirePortalPayload(HAND);
    private final List<String> notices = new ArrayList<>();
    private final List<PortalFire.Result> results = new ArrayList<>();
    private final Set<UUID> finalized = new HashSet<>();
    private final Set<UUID> charged = new LinkedHashSet<>();
    private final Set<UUID> replaced = new HashSet<>();
    private final Object winner = new Object();
    private ServerPlayer owner;
    private ItemStack gun;
    private PortalGunData.Target warm, cold;
    private UUID point;
    private long obsolete;
    private int ticks, stage, payments, requests, before, cases;
    private String test;
    private PortalLifecycle.Requested request;
    private Consumer<Boolean> callback;
    private PortalFire.Opener next;
    private CompletableFuture<Boolean> gate;

    public PortalFireProbe() {
        if (!Boolean.getBoolean("rick.test.fire")) return;
        MinecraftForge.EVENT_BUS.register(this);
        RickTechnologyApi.registerDimensionSource(COLD, COLD::equals, false, (s,d)->false, (s,d)->gate=new CompletableFuture<>());
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public void choose(PortalFire.Intent event) {
        if (event.player != owner) return;
        if ("same_position".equals(test)) {
            long first=PortalFire.nextSequence(), second=PortalFire.nextSequence();
            event.offer(PortalFire.Kind.EXPLICIT, second, event.target(), winner);
            event.offer(PortalFire.Kind.EXPLICIT, first, cold, new Object());
            event.offer(PortalFire.Kind.AUTOMATIC, Long.MAX_VALUE, cold);
        } else if ("temporary_cold".equals(test)) {
            event.offer(PortalFire.Kind.EXPLICIT,PortalFire.nextSequence(),
                    new PortalGunData.Target(17616,93,17616,warm.dimension(),false),winner);
        } else if ("saved".equals(test)) {
            event.offer(PortalFire.Kind.EXPLICIT, obsolete, cold);
            event.offer(PortalFire.Kind.AUTOMATIC, Long.MAX_VALUE, cold);
        }
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public void route(PortalFire.Route route) {
        if (route.player != owner) return;
        if ("inline".equals(test)) route.append((target,done,open)->{
            done.accept(false);
            done.accept(true);
            return OpenResult.PREPARING;
        });
        if ("defer".equals(test)) route.append((target,done,open)->{
            callback=done; next=open;
            return OpenResult.PREPARING;
        });
        if ("double_report".equals(test)) route.append((target,done,open)->{
            var actual=open.open(target,done);
            done.accept(false);
            return actual;
        });
        if ("veto".equals(test)) route.append((target,done,open)->{
            route.feedbackHandled();
            return OpenResult.FAILED;
        });
    }
    @SubscribeEvent public void request(PortalLifecycle.Requested event) {
        if (event.player == owner) { request=event; requests++; }
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public void ticketed(PortalLifecycle.TicketedDestination event) {
        if (event.request.player != owner) return;
        if ("empty_at_commit".equals(test)) PortalGunData.setFluid(gun,0,TIER);
        if ("reselect_join".equals(test)) confirm(warm);
    }
    @SubscribeEvent public void charge(PortalLifecycle.Charged event) {
        if (event.request.player != owner) return;
        check(event.receipt.fluid()==1 && event.receipt.energy()==TIER.defaultOpenEnergyCost(),"incorrect debit");
        check(charged.add(event.request.id),"duplicate receipt");
        payments++;
        balance("debit");
    }
    @SubscribeEvent public void closed(PortalLifecycle.Closed event) {
        if(event.close.reason!=PortalLifecycle.CloseReason.REPLACED)return;
        var id=event.close.endpoints.get(0).pairId();
        if(charged.contains(id))check(replaced.add(id),"duplicate replacement");
    }
    private void balance(String phase) {
        // The fourth shot can evict the first unused pair. Its independent refund may
        // already have settled when the probe next runs, even in the same server tick.
        int refunds=net.minecraftforge.fml.ModList.get().isLoaded("rick_technology_addon")?replaced.size():0;
        int net=10-payments+refunds;
        check(PortalGunData.fluid(gun)==net && PortalGunData.energy(gun)==net*TIER.defaultOpenEnergyCost(),
            phase+" incorrect balance, paid="+payments+" replaced="+replaced.size()+" refunds="+refunds);
    }
    @SubscribeEvent public void finish(PortalLifecycle.Finished event) {
        if (event.request.player != owner) return;
        check(finalized.add(event.request.id),"duplicate Finished");
        if ("replace_at_finish".equals(test) || "nested_choice".equals(test)) confirm(warm);
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public void result(PortalFire.Result event) {
        if (event.player != owner) return;
        check(event.stack==gun && event.hand==HAND,"wrong input identity");
        if (event.request != null) check(finalized.contains(event.request.id),"before cleanup");
        results.add(event);
    }

    @SuppressWarnings("unchecked")
    private void setup(ServerLevel world) {
        var server=world.getServer();
        owner=new ServerPlayer(server,world,new GameProfile(UUID.randomUUID(),"FireProbe")) {
            @Override public void displayClientMessage(Component text,boolean bar) {
                if (bar) notices.add(text.getContents() instanceof TranslatableContents t ? t.getKey() : text.getString());
            }
        };
        var connection=new Connection(PacketFlow.SERVERBOUND) {
            @Override public void send(Packet<?> packet) {}
            @Override public void send(Packet<?> packet,PacketSendListener listener) {}
        };
        owner.connection=new ServerGamePacketListenerImpl(server,connection,owner) {
            @Override public void send(Packet<?> packet) {}
            @Override public void send(Packet<?> packet,PacketSendListener listener) {}
        };
        owner.setGameMode(GameType.SURVIVAL);
        owner.setNoGravity(true);
        owner.connection.teleport(.5,80,.5,0,0);
        world.addNewPlayer(owner);
        Map<UUID,ServerPlayer> roster=ObfuscationReflectionHelper.getPrivateValue(PlayerList.class,server.getPlayerList(),"f_11197_");
        Objects.requireNonNull(roster).put(owner.getUUID(),owner);
        for (int x=-1;x<=2;x++) for (int z=-1;z<=2;z++) world.getChunk(x,z);
        gun=new ItemStack(ModItems.RICK_PORTAL_GUN.get());
        owner.setItemInHand(HAND,gun);
        fill();
        warm=new PortalGunData.Target(17,80,18,world.dimension().location(),false);
        cold=new PortalGunData.Target(14,80,14,COLD,false);
    }

    private void fill() {
        PortalGunData.setEnergy(gun,10*TIER.defaultOpenEnergyCost(),TIER);
        PortalGunData.setFluid(gun,10,TIER);
    }
    private void confirm(PortalGunData.Target target) {
        check(PlayerPortalTarget.commit(owner,HAND,target,3,false,target==warm?point:null),"manual selection refused");
    }
    private void fire(String name,boolean reset) {
        test=name; notices.clear(); before=results.size();
        if (reset) owner.getCooldowns().removeCooldown(gun.getItem());
        ModNetworking.fire(FIRE,owner);
    }
    private void expect(Reason reason,String notice) {
        check(results.size()==before+1, "wrong result count "+results.size()+" prior="+before);
        var result=results.get(before);
        check(result.reason==reason,"expected "+reason+" got "+result.reason);
        check(notices.equals(notice==null?List.of():List.of(notice)),"wrong notices "+notices);
        System.out.println("FIRE_CASE "+test+" reason="+reason+" handled="+result.handled+" messages="+notices+
                " requested="+(result.request!=null)+" charged="+payments);
        cases++;
    }
    private void pending() {
        check(results.size()==before,"preparing counted as a result");
        check(notices.equals(List.of(PREFIX+"portal_opened_generating")),"no preparation notice "+notices);
    }
    private void check(boolean ok,String detail) {
        if (!ok) throw new AssertionError(test+" "+detail);
    }

    private void interference() {
        test="interference";
        var world=owner.serverLevel();
        var pos=new net.minecraft.core.BlockPos(19,80,18);
        var emitterBlock=cn.zzydd.mcmod.rick_technology.registry.ModBlocks.SUPER_AETHER_EMITTER.get();
        world.setBlockAndUpdate(pos,emitterBlock.defaultBlockState());
        var emitter=(cn.zzydd.mcmod.rick_technology.block.entity.SubAetherEmitterBlockEntity)world.getBlockEntity(pos);
        emitter.receiveEnergy(emitter.energyCost(),false);
        notices.clear();
        // The previous green shot was accepted. The first powered tick closes both ends once.
        cn.zzydd.mcmod.rick_technology.block.entity.SubAetherEmitterBlockEntity.serverTick(
                world,pos,world.getBlockState(pos),emitter);
        check(notices.equals(List.of(PREFIX+"interference_blocked")),"late warning "+notices);
        var hands=(Map<?,?>)ObfuscationReflectionHelper.getPrivateValue(HeldGunDisplays.class,null,"OWNERS");
        Object state=hands.get(owner);
        try {
            var field=state.getClass().getDeclaredField("hands");field.setAccessible(true);
            Object hand=((Object[])field.get(state))[HAND.ordinal()];
            var reply=hand.getClass().getDeclaredField("reply");reply.setAccessible(true);
            check(reply.get(hand)==PortalLifecycle.ScreenBlock.JAMMED,"late JAMMED missing");
        } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
        var original=gun;
        for(var item:List.of(ModItems.PROTOTYPE_PORTAL_GUN.get(),ModItems.RICK_PORTAL_GUN.get(),ModItems.EVIL_MORTY_PORTAL_GUN.get())){
            gun=new ItemStack(item);
            owner.setItemInHand(HAND,gun);
            PortalGunData.setEnergy(gun,item.tier().defaultOpenEnergyCost(),item.tier());
            PortalGunData.setFluid(gun,1,item.tier());
            PlayerPortalTarget.save(owner,new PortalGunData.Target(2,80,2,world.dimension().location(),false),3);
            fire("interference_"+item.tier(),true);
            check(results.size()==before+1 && results.get(before).reason==Reason.INTERFERENCE,"wrong refusal");
            check(notices.equals(List.of(PREFIX+"interference_blocked")),"wrong notice "+notices);
            check(PortalGunData.fluid(gun)==1 && PortalGunData.energy(gun)==item.tier().defaultOpenEnergyCost(),"unexpected debit");
        }
        owner.setItemInHand(HAND,original);gun=original;
        System.out.println("INTERFERENCE_PASS late=1 glyph=JAMMED refusals=3");
    }

    @SubscribeEvent public void tick(TickEvent.ServerTickEvent event) {
        if (event.phase!=TickEvent.Phase.END || stage<0 || ++ticks<12) return;
        var server=event.getServer();
        try {
            check(ticks<260,"timeout at "+stage);
            switch(stage) {
                case 0 -> {
                    setup(server.overworld());
                    owner.getCooldowns().addCooldown(gun.getItem(),10);
                    fire("repeat_empty",false); expect(Reason.COOLDOWN,null);
                    fire("missing",true); expect(Reason.NO_TARGET,PREFIX+"target_missing");
                    confirm(warm);
                    PortalGunData.setEnergy(gun,0,TIER);
                    fire("energy",true); expect(Reason.NO_POWER,PREFIX+"energy_low");
                    fill(); PortalGunData.setFluid(gun,0,TIER);
                    fire("empty",true); expect(Reason.NO_FLUID,PREFIX+"fluid_empty");
                    fill();
                    fire("veto",true); expect(Reason.DENIED,null);
                    check(results.get(before).handled,"router veto was lost");
                    fire("inline",true); expect(Reason.FAILED,PREFIX+"portal_failed");
                    fire("defer",true); pending();
                    confirm(warm); notices.clear();
                    check(next.open(warm,callback)==OpenResult.FAILED,"old router opened a new request");
                    callback.accept(false);callback.accept(false);
                    expect(Reason.STALE,null);
                    check(requests==0 && payments==0,"early refusal created a pair");
                    fire("defer",true); pending();
                    PortalGunData.setFluid(gun,0,TIER);
                    fire("newer_denial",true); expect(Reason.NO_FLUID,PREFIX+"fluid_empty");
                    notices.clear(); before=results.size();test="late_denial";
                    callback.accept(false);expect(Reason.STALE,null);
                    fill();
                    confirm(cold);
                    fire("preparing",true); pending();
                    check(PortalPairService.isPreparing(owner),"missing native wait");
                    fire("repeat",false); expect(Reason.COOLDOWN,null);
                    fire("busy",true); expect(Reason.BUSY,null);
                    test="provider"; before=results.size();
                    gate.completeExceptionally(new CommandRuntimeException(Component.literal("provider_failure")));
                    stage++;
                }
                case 1 -> {
                    if (results.size()==before) return;
                    expect(Reason.PREPARATION_FAILED,"provider_failure");
                    check(!PortalPairService.isPreparing(owner) && requests==1,"real preparation leaked");
                    fire("cancel",true); pending(); notices.clear();
                    ModNetworking.closePortal(new ClosePortalPayload(request.id,false),owner);
                    gate.complete(false);
                    stage++;
                }
                case 2 -> {
                    if (results.size()==before) return;
                    expect(Reason.CANCELLED,null);
                    fire("replace_at_finish",true); pending(); notices.clear();
                    gate.complete(false);
                    stage++;
                }
                case 3 -> {
                    if (results.size()==before) return;
                    expect(Reason.STALE,null);
                    check(!PortalPairService.isPreparing(owner),"replacement lost");
                    confirm(cold);
                    fire("nested_choice",true); pending(); notices.clear();
                    check(!PlayerPortalTarget.commit(owner,HAND,cold,3,false),"old commit claimed a nested choice");
                    check(warm.equals(PlayerPortalTarget.saved(owner,gun)),"outer commit replaced a newer choice");
                    gate.complete(false);expect(Reason.STALE,null);
                    fire("empty_at_commit",true); expect(Reason.NO_FLUID,PREFIX+"fluid_empty");
                    check(PortalGunData.energy(gun)==10*TIER.defaultOpenEnergyCost(),"failed debit");
                    fill();
                    fire("reselect_join",true); expect(Reason.STALE,null);
                    check(payments==0,"reselection charged the old shot");
                    check(PortalWaypointStore.create(owner,"Saved",warm.x(),warm.y(),warm.z(),warm.dimension(),false,1),"no waypoint");
                    point=PortalWaypointStore.get(owner).get(0).id();
                    obsolete=PortalFire.nextSequence();
                    confirm(warm);
                    fire("same_position",true); expect(Reason.OPENED,PREFIX+"portal_opened");
                    check(request.source==winner && !request.panel && request.waypoint==null,"lost winning source or inherited favorite");
                    check(point.equals(PlayerPortalTarget.waypoint(owner,warm)),"panel was overwritten");
                    fire("saved",true); expect(Reason.OPENED,PREFIX+"portal_opened");
                    check(request.source==null && request.panel && point.equals(request.waypoint),"lost panel provenance");
                    check(payments==2 && requests==finalized.size() && PortalGunData.fluid(gun)==8,"incorrect net or cleanup");
                    fire("double_report",true); expect(Reason.OPENED,PREFIX+"portal_opened");
                    check(owner.getCooldowns().isOnCooldown(gun.getItem()),"router callback ate the real cooldown");
                    fire("temporary_cold",true); pending();
                    check(PortalPairService.isPreparing(owner),"expected a distant temporary offer");
                    notices.clear();
                    stage++;
                }
                case 4 -> {
                    if (results.size()==before) return;
                    expect(Reason.OPENED,null);
                    check(request.source==winner && request.selected.x()==17616 && request.waypoint==null && !request.panel,"cold target source");
                    check(PlayerPortalTarget.saved(owner,gun).equals(warm) &&
                            point.equals(PlayerPortalTarget.waypoint(owner,warm)),"temporary offer changed panel");
                    check(payments==4 && requests==finalized.size(),"cold fee");
                    balance("cold result");
                    stage++;
                }
                case 5 -> {
                    if(replaced.isEmpty())return;
                    check(replaced.size()==1 && replaced.contains(charged.iterator().next()),"wrong previous pair evicted");
                    balance("after first replacement");
                    System.out.println("FIRE_BALANCE_PASS paid="+payments+" replaced="+replaced.size()+" fluid="+PortalGunData.fluid(gun));
                    fire("defer",true); pending();
                    test="delayed_hot";notices.clear();
                    check(next.open(warm,callback)==OpenResult.OPENED,"deferred provider could not open a warm route");
                    callback.accept(false);callback.accept(true);
                    expect(Reason.OPENED,null);
                    check(owner.getCooldowns().isOnCooldown(gun.getItem()) && payments==5
                            && requests==finalized.size(),"lost hot cooldown or duplicate debit");
                    balance("delayed result");
                    interference();
                    System.out.println("FIRE_RESULT_PASS cases="+cases+" requested="+requests+" finished="+finalized.size()+" paid="+payments);
                    stage=-1;server.halt(false);
                }
            }
        } catch(Throwable error) {
            error.printStackTrace();
            System.out.println("FIRE_RESULT_FAIL stage="+stage+" case="+test);
            stage=-1;server.halt(false);
        }
    }
}
