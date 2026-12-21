package cn.zzydd.mcmod.rick_technology.testing;

import cn.zzydd.mcmod.rick_technology.api.PortalLifecycle;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import cn.zzydd.mcmod.rick_technology.network.FirePortalPayload;
import cn.zzydd.mcmod.rick_technology.network.ModNetworking;
import cn.zzydd.mcmod.rick_technology.portal.PortalPeek;
import cn.zzydd.mcmod.rick_technology.registry.ModItems;
import cn.zzydd.mcmod.rick_technology.waypoint.PlayerPortalTarget;
import com.mojang.authlib.GameProfile;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** 单独编译成 Forge 测试模组。只在新建的平坦生存专服上用 -Drick.test.floor=true 启动。 */
@Mod("floor_portal_probe")
public final class FloorPortalProbe {
    private Session shooter, guest;
    private int tick, charged, owners, visitors;

    public FloorPortalProbe() {
        if (Boolean.getBoolean("rick.test.floor")) MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent public void charged(PortalLifecycle.Charged event) {
        if (event.request.player == shooter.player) charged++;
    }

    @SubscribeEvent public void arrived(PortalLifecycle.Traversed event) {
        if (event.traveller == shooter.player) owners++;
        if (event.traveller == guest.player) visitors++;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        var server = event.getServer();
        try {
            if (++tick == 4) {
                var level = server.overworld();
                for (int x : new int[]{8, 40}) {
                    for (var pos : BlockPos.betweenClosed(x - 3, 95, 4, x + 3, 95, 15))
                        level.setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
                }
                // 枪主瞄准前方一格。客人站在另一侧，潜行离开必须经过门心。
                shooter = new Session(level, "Shooter", 8.5, 0, 58);
                guest = new Session(level, "Guest", 10.5, 180, 83);
                var gun = new ItemStack(ModItems.RICK_PORTAL_GUN.get());
                PortalGunData.setEnergy(gun, 100000, PortalGunTier.RICK);
                PortalGunData.setFluid(gun, 20, PortalGunTier.RICK);
                shooter.player.setItemInHand(InteractionHand.MAIN_HAND, gun);
                PlayerPortalTarget.save(shooter.player, new PortalGunData.Target(40, 96, 8, level.dimension().location(), false), 4);
                ModNetworking.fire(new FirePortalPayload(InteractionHand.MAIN_HAND), shooter.player);
            }
            if (tick < 4) return;
            if (tick > 100) throw new AssertionError("no automatic floor traversal");
            if (owners == 0) return;
            if (owners != 1 || visitors != 0 || charged != 1 || shooter.player.getX() < 38)
                throw new AssertionError("wrong traveller or repeated charge");

            // 在下一次连接 tick 之前确认传送并迈一步，才能检出旧 firstGood 引发的额外纠正。
            shooter.handleAcceptTeleportPacket(new ServerboundAcceptTeleportationPacket(shooter.teleport));
            double next = shooter.player.getX() + .05;
            shooter.walk(next, shooter.player.getZ());
            if (shooter.positions != 1 || Math.abs(shooter.player.getX() - next) > 1e-5)
                throw new AssertionError("first step corrected");
            guest.player.setShiftKeyDown(true);
            PortalPeek.input(guest.player, PortalPeek.SNEAK | PortalPeek.FORWARD);
            for (int i = 1; i <= 36; i++) {
                guest.walk(8.5, 10.5 - i * .1);
                if (visitors != 0 || PortalPeek.isObserving(guest.player))
                    throw new AssertionError("sneaking guest caught at step " + i);
            }
            if (guest.player.getZ() > 7 || charged != 1) throw new AssertionError("guest did not leave");
            System.out.println("FLOOR_PORTAL_PASS owner=1 guest=0 paid=1 corrections=0");
        } catch (Throwable failure) {
            System.out.println("FLOOR_PORTAL_FAIL " + failure);
            failure.printStackTrace();
        }
        server.halt(false);
    }

    /** 使用原版移动包处理器和 Forge 实体，连接只记录服务端发回的位置包。 */
    private static final class Session extends ServerGamePacketListenerImpl {
        int positions, teleport;
        Session(ServerLevel level, String name, double z, float yaw, float pitch) {
            super(level.getServer(), new Connection(PacketFlow.SERVERBOUND),
                    new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), name)));
            player.connection = this;
            player.moveTo(8.5, 96, z, yaw, pitch);
            player.setNoGravity(true);
            level.addNewPlayer(player);
            tick();
            player.setOnGround(true);
            positions = 0;
        }
        void walk(double x, double z) {
            handleMovePlayer(new ServerboundMovePlayerPacket.Pos(x, player.getY(), z, true));
        }
        @Override public void send(Packet<?> packet) {
            if (packet instanceof ClientboundPlayerPositionPacket pos) {
                teleport = pos.getId();
                positions++;
            }
        }
        @Override public void send(Packet<?> packet, PacketSendListener listener) { send(packet); }
        @Override public boolean isAcceptingMessages() { return true; }
    }
}
