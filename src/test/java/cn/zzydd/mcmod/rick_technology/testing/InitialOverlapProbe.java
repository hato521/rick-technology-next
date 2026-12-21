package cn.zzydd.mcmod.rick_technology.testing;

import cn.zzydd.mcmod.rick_technology.api.PortalLifecycle;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import cn.zzydd.mcmod.rick_technology.network.FirePortalPayload;
import cn.zzydd.mcmod.rick_technology.network.ModNetworking;
import cn.zzydd.mcmod.rick_technology.portal.PortalEntity;
import cn.zzydd.mcmod.rick_technology.portal.PortalGameEvents;
import cn.zzydd.mcmod.rick_technology.portal.PortalPairService;
import cn.zzydd.mcmod.rick_technology.portal.PortalPlacementService;
import cn.zzydd.mcmod.rick_technology.registry.ModItems;
import cn.zzydd.mcmod.rick_technology.util.EntityPortalData;
import cn.zzydd.mcmod.rick_technology.waypoint.PlayerPortalTarget;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.UUID;

/** 单独编成 Forge 测试模组。只在新建的平坦生存专服启用 -Drick.test.overlap=true。 */
@Mod("initial_overlap_probe")
public final class InitialOverlapProbe {
    private static final Vec3 EXIT = new Vec3(24.5, 96.9, 8.5);
    private static final Vec3 FEET = new Vec3(24.5, 96, 8.5);
    private PortalEntity entry, exit;
    private Cow selected;
    private ServerPlayer shooter;
    private int age, charges, passages;

    public InitialOverlapProbe() {
        if (Boolean.getBoolean("rick.test.overlap")) MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent public void place(PortalLifecycle.InitialPlacement event) {
        if (event.request.player == shooter)
            event.destination = new PortalPlacementService.Placement(EXIT, Direction.NORTH);
    }

    @SubscribeEvent public void ready(PortalLifecycle.Ready event) {
        if (event.request.player != shooter) return;
        entry = event.source;
        exit = event.destination;
        check(!event.protectInitialOverlap(UUID.randomUUID()), "absent target");
        check(!event.protectInitialOverlap(shooter.getUUID()), "outside the exit");
        check(event.protectInitialOverlap(selected.getUUID()), "on the exit");
        check(!event.protectInitialOverlap(selected.getUUID()), "one selection only");
    }

    @SubscribeEvent public void charge(PortalLifecycle.Charged event) {
        if (event.request.player == shooter) charges++;
    }

    @SubscribeEvent public void travel(PortalLifecycle.Traversed event) {
        if (event.traveller == selected) {
            check(event.source == exit && event.destination == entry, "wrong endpoints");
            passages++;
        }
    }

    @SubscribeEvent public void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        var server = event.getServer();
        try {
            if (++age == 15) open(server.overworld());
            check(age < 140, "no ready door");
            if (age < 60 || exit == null || !exit.transmissionEnabled()) return;
            check(protectedAt(exit) && !protectedAt(entry), "guard must belong to the destination");
            check(!exit.restoreInitialOverlap(shooter.getUUID()), "live portal cannot import saved state");
            check(!EntityPortalData.hasExitLock(selected), "initial contact is not travel");
            walk(.15);
            walk(-.15);
            check(protectedAt(exit) && passages == 0, "local crossing consumed the guard");

            // A read-only query must not release the guard even if the next movement is already outside.
            Vec3 previous = selected.position();
            selected.setPos(FEET.add(0, 0, -3));
            check(PortalPairService.nearbyPortals(server.overworld(), exit.getBoundingBox()).contains(exit)
                    && protectedAt(exit), "read-only query consumed the departure");
            PortalGameEvents.acceptedMovement(selected, previous);
            check(passages == 0 && !protectedAt(exit), "outward step");
            check(!exit.restoreInitialOverlap(selected.getUUID()), "live portal rearmed after departure");
            walk(0);
            check(passages == 1 && charges == 1 && selected.distanceToSqr(entry.position()) < 16,
                    "actual return did not consume the original shot");
            check(entry.getUUID().equals(EntityPortalData.exitLock(selected)), "real exit lock missing");
            System.out.println("INITIAL_OVERLAP_PASS charges=1 departures=1 traversals=1");
        } catch (Throwable error) {
            System.out.println("INITIAL_OVERLAP_FAIL " + error);
            error.printStackTrace();
        }
        server.halt(false);
    }

    private void open(ServerLevel level) {
        for (var pos : BlockPos.betweenClosed(4, 95, 2, 28, 95, 15))
            level.setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
        selected = EntityType.COW.create(level);
        selected.setNoAi(true);
        selected.setNoGravity(true);
        selected.setPos(FEET);
        check(level.addFreshEntity(selected), "missing target");
        shooter = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), "OverlapOwner"));
        shooter.connection = new ServerGamePacketListenerImpl(level.getServer(), new Connection(PacketFlow.SERVERBOUND), shooter) {
            @Override public void send(Packet<?> packet) {}
            @Override public void send(Packet<?> packet, PacketSendListener listener) {}
        };
        shooter.moveTo(8.5, 96, 4.5, 0, 0);
        shooter.setNoGravity(true);
        level.addNewPlayer(shooter);
        var gun = new ItemStack(ModItems.RICK_PORTAL_GUN.get());
        PortalGunData.setEnergy(gun, 100000, PortalGunTier.RICK);
        PortalGunData.setFluid(gun, 20, PortalGunTier.RICK);
        shooter.setItemInHand(InteractionHand.MAIN_HAND, gun);
        PlayerPortalTarget.save(shooter, new PortalGunData.Target(24, 96, 8, level.dimension().location(), false), 4);
        ModNetworking.fire(new FirePortalPayload(InteractionHand.MAIN_HAND), shooter);
    }

    private void walk(double offset) {
        Vec3 from = selected.position();
        selected.setPos(FEET.add(0, 0, offset));
        PortalGameEvents.acceptedMovement(selected, from);
    }

    private boolean protectedAt(PortalEntity endpoint) {
        CompoundTag tag = endpoint.saveWithoutId(new CompoundTag());
        return tag.hasUUID("InitialOverlap") && tag.getUUID("InitialOverlap").equals(selected.getUUID());
    }

    private static void check(boolean condition, String detail) {
        if (!condition) throw new AssertionError(detail);
    }
}
