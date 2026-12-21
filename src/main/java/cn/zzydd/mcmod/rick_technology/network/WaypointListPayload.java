package cn.zzydd.mcmod.rick_technology.network;

import cn.zzydd.mcmod.rick_technology.waypoint.PortalWaypoint;
import cn.zzydd.mcmod.rick_technology.waypoint.WaypointSortMode;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.InteractionHand;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

public record WaypointListPayload(InteractionHand hand, int maximum, WaypointSortMode sortMode,
                                  boolean descending, List<PortalWaypoint> waypoints) {
    public static WaypointListPayload decode(FriendlyByteBuf buffer) {
        InteractionHand hand = InteractionHand.values()[Math.max(0, Math.min(buffer.readVarInt(), 1))];
        int maximum = Math.max(1, Math.min(buffer.readVarInt(), 1000));
        WaypointSortMode sortMode = WaypointSortMode.byId(buffer.readVarInt());
        boolean descending = buffer.readBoolean();
        int count = Math.max(0, Math.min(buffer.readVarInt(), 1000));
        List<PortalWaypoint> entries = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            entries.add(new PortalWaypoint(buffer.readUUID(), buffer.readUtf(32), buffer.readInt(), buffer.readInt(),
                    buffer.readInt(), buffer.readResourceLocation(), buffer.readBoolean(),
                    buffer.readVarInt(), buffer.readLong(), buffer.readBoolean()
                            ? new PortalWaypoint.Origin(buffer.readUUID(),buffer.readBoolean()) : null));
        }
        return new WaypointListPayload(hand, maximum, sortMode, descending, List.copyOf(entries));
    }

    public static void encode(WaypointListPayload payload, FriendlyByteBuf buffer) {
        buffer.writeVarInt(payload.hand.ordinal());
        buffer.writeVarInt(payload.maximum);
        buffer.writeVarInt(payload.sortMode.ordinal());
        buffer.writeBoolean(payload.descending);
        buffer.writeVarInt(payload.waypoints.size());
        for (PortalWaypoint entry : payload.waypoints) {
            buffer.writeUUID(entry.id());
            buffer.writeUtf(entry.name(), 32);
            buffer.writeInt(entry.x()); buffer.writeInt(entry.y()); buffer.writeInt(entry.z());
            buffer.writeResourceLocation(entry.dimension());
            buffer.writeBoolean(entry.horizontal());
            buffer.writeVarInt(entry.color());
            buffer.writeLong(entry.createdAt());
            buffer.writeBoolean(entry.origin()!=null);
            if (entry.origin()!=null) {
                buffer.writeUUID(entry.origin().history());
                buffer.writeBoolean(entry.origin().destination());
            }
        }
    }

    public static void handle(WaypointListPayload payload, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> ModNetworking.receiveWaypoints(payload));
        context.setPacketHandled(true);
    }
}
