package cn.zzydd.mcmod.rick_technology.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

public record RandomPortalTargetPayload(InteractionHand hand, ResourceLocation dimension, Result result, int x, int y, int z) {
    public enum Result { SELECTED, DIMENSION, EMPTY }

    public static RandomPortalTargetPayload decode(FriendlyByteBuf buffer) {
        return new RandomPortalTargetPayload(
                InteractionHand.values()[Math.max(0, Math.min(buffer.readVarInt(), 1))],
                buffer.readResourceLocation(), buffer.readEnum(Result.class),buffer.readInt(), buffer.readInt(), buffer.readInt());
    }

    public static void encode(RandomPortalTargetPayload payload, FriendlyByteBuf buffer) {
        buffer.writeVarInt(payload.hand.ordinal());
        buffer.writeResourceLocation(payload.dimension);
        buffer.writeEnum(payload.result);
        buffer.writeInt(payload.x); buffer.writeInt(payload.y); buffer.writeInt(payload.z);
    }

    public static void handle(RandomPortalTargetPayload payload, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> ModNetworking.receiveRandomTarget(payload));
        context.setPacketHandled(true);
    }
}
