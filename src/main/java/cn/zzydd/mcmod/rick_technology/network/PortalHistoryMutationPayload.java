package cn.zzydd.mcmod.rick_technology.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.InteractionHand;
import net.minecraftforge.network.NetworkEvent;

import java.util.UUID;
import java.util.function.Supplier;

public record PortalHistoryMutationPayload(Action action, InteractionHand hand, UUID id) {
    public enum Action { DELETE, CLEAR }
    public static final UUID NO_ID = new UUID(0L, 0L);

    public static PortalHistoryMutationPayload decode(FriendlyByteBuf buffer) {
        return new PortalHistoryMutationPayload(Action.values()[Math.max(0, Math.min(buffer.readVarInt(), 1))],
                InteractionHand.values()[Math.max(0, Math.min(buffer.readVarInt(), 1))], buffer.readUUID());
    }

    public static void encode(PortalHistoryMutationPayload payload, FriendlyByteBuf buffer) {
        buffer.writeVarInt(payload.action.ordinal());
        buffer.writeVarInt(payload.hand.ordinal());
        buffer.writeUUID(payload.id);
    }

    public static void handle(PortalHistoryMutationPayload payload, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> ModNetworking.mutatePortalHistory(payload, context.getSender()));
        context.setPacketHandled(true);
    }
}
