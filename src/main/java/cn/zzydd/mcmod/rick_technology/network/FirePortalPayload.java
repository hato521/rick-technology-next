package cn.zzydd.mcmod.rick_technology.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.InteractionHand;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

public record FirePortalPayload(InteractionHand hand) {
    public static FirePortalPayload decode(FriendlyByteBuf buffer) {
        return new FirePortalPayload(InteractionHand.values()[Math.max(0, Math.min(buffer.readVarInt(), 1))]);
    }

    public static void encode(FirePortalPayload payload, FriendlyByteBuf buffer) {
        buffer.writeVarInt(payload.hand.ordinal());
    }

    public static void handle(FirePortalPayload payload, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        if (payload.hand()==InteractionHand.MAIN_HAND) context.enqueueWork(() -> ModNetworking.fire(payload, context.getSender()));
        context.setPacketHandled(true);
    }
}
