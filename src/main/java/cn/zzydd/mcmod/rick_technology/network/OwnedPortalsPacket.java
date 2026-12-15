package cn.zzydd.mcmod.rick_technology.network;

import cn.zzydd.mcmod.rick_technology.client.OwnedPortalSelection;
import cn.zzydd.mcmod.rick_technology.portal.PortalPairService;
import cn.zzydd.mcmod.rick_technology.portal.PortalStyle;
import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.PacketDistributor;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Supplier;

/** Owner-only geometry includes untracked ends. Selection never requests a chunk or a tracking ticket. */
public record OwnedPortalsPacket(List<Pair> pairs) {
    public record Endpoint(UUID entityId, int trackingId, ResourceLocation dimension, Vec3 center, Direction normal) {}
    public record Pair(UUID id, long order, PortalStyle style, boolean emergency, long deadline, List<Endpoint> endpoints) {}

    private record Sent(Level world, long revision) {}
    private static final Map<ServerPlayer, Sent> SENT = new WeakHashMap<>();

    public void encode(FriendlyByteBuf b) {
        b.writeCollection(pairs, (buf, pair) -> {
            buf.writeUUID(pair.id());
            buf.writeLong(pair.order());
            buf.writeEnum(pair.style());
            buf.writeBoolean(pair.emergency());
            buf.writeLong(pair.deadline());
            buf.writeCollection(pair.endpoints(), (wire, end) -> {
                wire.writeUUID(end.entityId());
                wire.writeVarInt(end.trackingId());
                wire.writeResourceLocation(end.dimension());
                wire.writeDouble(end.center().x);
                wire.writeDouble(end.center().y);
                wire.writeDouble(end.center().z);
                wire.writeEnum(end.normal());
            });
        });
    }

    public static OwnedPortalsPacket decode(FriendlyByteBuf b) {
        return new OwnedPortalsPacket(b.readList(buf -> new Pair(buf.readUUID(), buf.readLong(),
                buf.readEnum(PortalStyle.class), buf.readBoolean(), buf.readLong(),
                buf.readList(wire -> new Endpoint(wire.readUUID(), wire.readVarInt(), wire.readResourceLocation(),
                        new Vec3(wire.readDouble(), wire.readDouble(), wire.readDouble()), wire.readEnum(Direction.class))))));
    }

    public static void handle(OwnedPortalsPacket packet, Supplier<NetworkEvent.Context> supplier) {
        var context = supplier.get();
        context.enqueueWork(() -> OwnedPortalSelection.receive(packet));
        context.setPacketHandled(true);
    }

    static void afterPortalTick(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            long revision = PortalPairService.ownedRevision(player);
            Sent previous = SENT.get(player);
            if (previous != null && previous.world() == player.level() && previous.revision() == revision) continue;
            SENT.put(player, new Sent(player.level(), revision));
            var packet = new OwnedPortalsPacket(PortalPairService.ownedPairs(player));
            ModNetworking.channel().send(PacketDistributor.PLAYER.with(() -> player), packet);
        }
    }
}
