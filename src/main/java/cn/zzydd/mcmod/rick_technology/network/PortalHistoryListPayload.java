package cn.zzydd.mcmod.rick_technology.network;

import cn.zzydd.mcmod.rick_technology.history.PortalHistoryEntry;
import cn.zzydd.mcmod.rick_technology.portal.PortalStyle;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.InteractionHand;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * One page of portal history, aligned with the 1.21.1 build: the server sends
 * at most {@link #PAGE_SIZE} entries per packet together with the page offset
 * and the total entry count, so configurations above 100 entries are no longer
 * truncated by the client decode cap.
 */
public record PortalHistoryListPayload(InteractionHand hand, int offset, int total,
                                       List<PortalHistoryEntry> entries) {
    public static final int PAGE_SIZE = 100;

    public static PortalHistoryListPayload decode(FriendlyByteBuf buffer) {
        InteractionHand hand = InteractionHand.values()[Math.max(0, Math.min(buffer.readVarInt(), 1))];
        int offset = Math.max(0, buffer.readVarInt());
        int total = Math.max(0, buffer.readVarInt());
        int count = buffer.readVarInt();
        if (count < 0 || count > PAGE_SIZE) {
            throw new IllegalArgumentException("Portal history page exceeds " + PAGE_SIZE + " entries");
        }
        List<PortalHistoryEntry> entries = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            entries.add(new PortalHistoryEntry(buffer.readUUID(), endpoint(buffer), endpoint(buffer),
                    PortalStyle.byId(buffer.readVarInt()), buffer.readLong()));
        }
        return new PortalHistoryListPayload(hand, offset, total, List.copyOf(entries));
    }

    public static void encode(PortalHistoryListPayload payload, FriendlyByteBuf buffer) {
        buffer.writeVarInt(payload.hand.ordinal());
        buffer.writeVarInt(Math.max(0, payload.offset));
        buffer.writeVarInt(Math.max(0, payload.total));
        if (payload.entries.size() > PAGE_SIZE) {
            throw new IllegalArgumentException("Portal history page exceeds " + PAGE_SIZE + " entries");
        }
        buffer.writeVarInt(payload.entries.size());
        for (PortalHistoryEntry entry : payload.entries) {
            buffer.writeUUID(entry.id());
            endpoint(buffer, entry.source());
            endpoint(buffer, entry.destination());
            buffer.writeVarInt(entry.style().ordinal());
            buffer.writeLong(entry.createdAt());
        }
    }

    public static void handle(PortalHistoryListPayload payload, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> ModNetworking.receivePortalHistory(payload));
        context.setPacketHandled(true);
    }

    private static PortalHistoryEntry.Endpoint endpoint(FriendlyByteBuf buffer) {
        return new PortalHistoryEntry.Endpoint(buffer.readInt(), buffer.readInt(), buffer.readInt(),
                buffer.readResourceLocation(), buffer.readBoolean());
    }

    private static void endpoint(FriendlyByteBuf buffer, PortalHistoryEntry.Endpoint endpoint) {
        buffer.writeInt(endpoint.x()); buffer.writeInt(endpoint.y()); buffer.writeInt(endpoint.z());
        buffer.writeResourceLocation(endpoint.dimension());
        buffer.writeBoolean(endpoint.horizontal());
    }
}
