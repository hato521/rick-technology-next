package cn.zzydd.mcmod.rick_technology.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

public record RandomPortalTargetRequestPayload(InteractionHand hand, ResourceLocation dimension) {
    public static RandomPortalTargetRequestPayload decode(FriendlyByteBuf buffer) {
        return new RandomPortalTargetRequestPayload(
                InteractionHand.values()[Math.max(0, Math.min(buffer.readVarInt(), 1))],
                buffer.readResourceLocation());
    }

    public static void encode(RandomPortalTargetRequestPayload payload, FriendlyByteBuf buffer) {
        buffer.writeVarInt(payload.hand.ordinal());
        buffer.writeResourceLocation(payload.dimension);
    }

    public static void handle(RandomPortalTargetRequestPayload payload, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> ModNetworking.requestRandomTarget(payload, context.getSender()));
        context.setPacketHandled(true);
    }
}
