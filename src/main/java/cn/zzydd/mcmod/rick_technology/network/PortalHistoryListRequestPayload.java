package cn.zzydd.mcmod.rick_technology.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.InteractionHand;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Requests a page of portal history starting at {@code offset}, aligned with the
 * 1.21.1 build. The screen loads further pages on demand when scrolled to the
 * bottom instead of receiving the whole history at once.
 */
public record PortalHistoryListRequestPayload(InteractionHand hand, int offset) {
    public static PortalHistoryListRequestPayload decode(FriendlyByteBuf buffer) {
        return new PortalHistoryListRequestPayload(
                InteractionHand.values()[Math.max(0, Math.min(buffer.readVarInt(), 1))],
                Math.max(0, buffer.readVarInt()));
    }

    public static void encode(PortalHistoryListRequestPayload payload, FriendlyByteBuf buffer) {
        buffer.writeVarInt(payload.hand.ordinal());
        buffer.writeVarInt(Math.max(0, payload.offset));
    }

    public static void handle(PortalHistoryListRequestPayload payload, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> ModNetworking.requestPortalHistory(payload, context.getSender()));
        context.setPacketHandled(true);
    }
}
