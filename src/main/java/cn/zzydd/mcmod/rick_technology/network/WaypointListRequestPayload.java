package cn.zzydd.mcmod.rick_technology.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.InteractionHand;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

public record WaypointListRequestPayload(InteractionHand hand) {
    public static WaypointListRequestPayload decode(FriendlyByteBuf buffer) {
        return new WaypointListRequestPayload(InteractionHand.values()[Math.max(0, Math.min(buffer.readVarInt(), 1))]);
    }

    public static void encode(WaypointListRequestPayload payload, FriendlyByteBuf buffer) {
        buffer.writeVarInt(payload.hand.ordinal());
    }

    public static void handle(WaypointListRequestPayload payload, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> ModNetworking.requestWaypoints(payload, context.getSender()));
        context.setPacketHandled(true);
    }
}
