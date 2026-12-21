package cn.zzydd.mcmod.rick_technology.testing;

import cn.zzydd.mcmod.rick_technology.api.PortalLifecycle;
import cn.zzydd.mcmod.rick_technology.api.PortalSeverancePolicy;
import cn.zzydd.mcmod.rick_technology.api.RickTechnologyApi;
import cn.zzydd.mcmod.rick_technology.config.GearSettings;
import cn.zzydd.mcmod.rick_technology.config.PortalClosingDamageMode;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import cn.zzydd.mcmod.rick_technology.network.ClosePortalPayload;
import cn.zzydd.mcmod.rick_technology.network.FirePortalPayload;
import cn.zzydd.mcmod.rick_technology.network.ModNetworking;
import cn.zzydd.mcmod.rick_technology.portal.PortalEntity;
import cn.zzydd.mcmod.rick_technology.portal.PortalPairService;
import cn.zzydd.mcmod.rick_technology.portal.PortalPlacementService;
import cn.zzydd.mcmod.rick_technology.portal.PortalSeveranceDamageSource;
import cn.zzydd.mcmod.rick_technology.registry.ModItems;
import cn.zzydd.mcmod.rick_technology.waypoint.PlayerPortalTarget;
import com.mojang.authlib.GameProfile;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** 独立 Forge 测试模组。仅在新建的本体平坦生存专服以 -Drick.test.closing=true 运行。 */
@Mod("portal_closing_probe")
public final class PortalClosingProbe {
    private enum Case { NATIVE, GUARDED, REPLACED, FILTERED, CONFLICT, PASSIVE, NO_FALLBACK, NATIVE_AGAIN }
    private ServerPlayer owner;
    private PortalEntity first, second;
    private LivingEntity target;
    private Case scenario;
    private int index, age, hits, payments, closed;
    private boolean closing, protectedNow, blocked, finished;

    public PortalClosingProbe() {
        if (!Boolean.getBoolean("rick.test.closing")) return;
        var id = ResourceLocation.fromNamespaceAndPath("portal_closing_probe", "first");
        RickTechnologyApi.registerTransmissionVeto(id, portal -> blocked && portal == first);
        RickTechnologyApi.registerTransmissionVeto(ResourceLocation.fromNamespaceAndPath("portal_closing_probe", "second"),
                portal -> blocked && portal == second);
        try {
            RickTechnologyApi.registerTransmissionVeto(id, portal -> true);
            throw new AssertionError("duplicate registration accepted");
        } catch (IllegalArgumentException expected) {
            // Both original vetoes must remain active after the rejected registration.
        }
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent public void place(PortalLifecycle.InitialPlacement event) {
        if (event.request.player != owner) return;
        // 一个生物同时与两端相交。未命中的第一端不能消耗第二端的机会。
        event.source = new PortalPlacementService.Placement(new Vec3(8.5, 96.9, 8.4), Direction.NORTH);
        event.destination = new PortalPlacementService.Placement(new Vec3(8.5, 96.9, 8.6), Direction.SOUTH);
    }

    @SubscribeEvent public void charged(PortalLifecycle.Charged event) {
        if (event.request.player == owner) payments++;
    }

    @SubscribeEvent public void opened(PortalLifecycle.Ready event) {
        if (event.request.player != owner) return;
        first = event.source;
        second = event.destination;
    }

    @SubscribeEvent public void closing(PortalLifecycle.Closing event) {
        if (!event.endpoints.contains(first)) return;
        check(event.fullyFormed, "not formed");
        event.protectFromSeverance((door, mode) -> false);
        event.protectFromSeverance((door, mode) -> protectedNow);
        if (scenario == Case.NATIVE || scenario == Case.NATIVE_AGAIN) return;
        event.offerSeverance(new Policy());
        if (scenario == Case.CONFLICT) event.offerSeverance(new Policy());
    }

    private final class Policy implements PortalSeverancePolicy {
        @Override public PortalClosingDamageMode mode(PortalEntity door, PortalClosingDamageMode configured) {
            return PortalClosingDamageMode.MAX;
        }
        @Override public boolean useFullFace() { return true; }
        @Override public boolean canHit(PortalEntity door, LivingEntity entity) {
            return entity == target && (scenario != Case.FILTERED || door == second);
        }
        @Override public boolean hurt(PortalEntity door, LivingEntity entity, DamageSource source) {
            check(source instanceof PortalSeveranceDamageSource && source.getEntity() == owner, "damage attribution");
            check(++hits == 1 && entity == target, "duplicate or wrong target");
            if (scenario == Case.NO_FALLBACK) return false;
            return entity.hurt(source, 2);
        }
    }

    @SubscribeEvent public void closed(PortalLifecycle.Closed event) {
        if (event.close.endpoints.contains(first)) closed++;
    }

    @SubscribeEvent public void tick(TickEvent.ServerTickEvent event) {
        if (finished || event.phase != TickEvent.Phase.END || event.getServer().getTickCount() < 20) return;
        var server = event.getServer();
        try {
            var level = server.overworld();
            if (owner == null) start(level);
            if (scenario == null) open(level);
            check(++age < 160, "timeout");
            if (first == null || second == null) return;
            if (!closing) {
                if (first.fullyFormed() && second.fullyFormed()) close(level);
                return;
            }
            if (closed == 0) {
                check(target.getHealth() == 10 && hits == 0, "early damage");
                return;
            }
            boolean nativeHit = scenario == Case.NATIVE || scenario == Case.NATIVE_AGAIN || scenario == Case.PASSIVE;
            boolean hurt = scenario == Case.REPLACED || scenario == Case.FILTERED;
            check(hits == (hurt || scenario == Case.NO_FALLBACK ? 1 : 0), "policy count");
            check(target.getHealth() == (nativeHit ? 0 : hurt ? 8 : 10), "health=" + target.getHealth());
            check(closed == 1 && payments == index + 1 && first.isRemoved() && second.isRemoved(), "lifecycle");
            System.out.println("CLOSING_CASE " + scenario + " hits=" + hits + " health=" + target.getHealth());
            target.discard();
            scenario = null;
            if (++index < Case.values().length) return;
            System.out.println("CLOSING_CONTRACT_PASS cases=" + index + " payments=" + payments);
        } catch (Throwable failure) {
            System.out.println("CLOSING_CONTRACT_FAIL " + failure);
            failure.printStackTrace();
        }
        finished = true;
        server.halt(false);
    }

    private void start(ServerLevel level) {
        for (var pos : BlockPos.betweenClosed(4, 95, 1, 13, 95, 13))
            level.setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
        owner = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), "CloseOwner"));
        owner.connection = new ServerGamePacketListenerImpl(level.getServer(), new Connection(PacketFlow.SERVERBOUND), owner) {
            @Override public void send(Packet<?> packet) {}
            @Override public void send(Packet<?> packet, PacketSendListener listener) {}
        };
        owner.moveTo(8.5, 96, 4.5, 0, 0);
        owner.setNoGravity(true);
        level.addNewPlayer(owner);
        GearSettings.accept(owner, Map.of("open", "12", "close", "16"));
    }

    private void open(ServerLevel level) {
        scenario = Case.values()[index];
        hits = closed = age = 0;
        first = second = null;
        closing = protectedNow = false;
        var gun = new ItemStack(ModItems.RICK_PORTAL_GUN.get());
        PortalGunData.setEnergy(gun, 100000, PortalGunTier.RICK);
        PortalGunData.setFluid(gun, 20, PortalGunTier.RICK);
        owner.getCooldowns().removeCooldown(gun.getItem());
        owner.setItemInHand(InteractionHand.MAIN_HAND, gun);
        PlayerPortalTarget.save(owner, new PortalGunData.Target(8, 96, 8, level.dimension().location(), false), 4);
        ModNetworking.fire(new FirePortalPayload(InteractionHand.MAIN_HAND), owner);
    }

    private void close(ServerLevel level) {
        blocked = true;
        first.setTransmissionEnabled(true);
        second.setTransmissionEnabled(true);
        check(!first.transmissionEnabled() && !second.transmissionEnabled(), "direct write bypassed veto");
        PortalPairService.refreshTransmissionState(second);
        check(!first.transmissionEnabled() && !second.transmissionEnabled(), "veto bypassed");
        blocked = false;
        PortalPairService.refreshTransmissionState(first);
        check(first.transmissionEnabled() && second.transmissionEnabled(), "veto stuck");
        var cow = EntityType.COW.create(level);
        cow.setNoAi(true);
        cow.setNoGravity(true);
        cow.setPos(8.5, 96, 8.5);
        target = cow;
        check(level.addFreshEntity(cow), "target not added");
        closing = true;
        if (scenario == Case.PASSIVE) PortalPairService.beginClosing(first, null, PortalLifecycle.CloseReason.EXPIRED);
        else ModNetworking.closePortal(new ClosePortalPayload(first.pairId(), false, ClosePortalPayload.Action.TAP), owner);
        protectedNow = scenario == Case.GUARDED;
    }

    private void check(boolean ok, String detail) {
        if (!ok) throw new AssertionError(scenario + " " + detail);
    }
}
