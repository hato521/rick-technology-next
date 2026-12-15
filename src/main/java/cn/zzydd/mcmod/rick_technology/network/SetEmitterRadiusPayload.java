package cn.zzydd.mcmod.rick_technology.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

public record SetEmitterRadiusPayload(BlockPos pos, int radius, int redstoneMode) {
    public static SetEmitterRadiusPayload decode(FriendlyByteBuf buffer) {
        return new SetEmitterRadiusPayload(buffer.readBlockPos(), buffer.readVarInt(), buffer.readVarInt());
    }

    public static void encode(SetEmitterRadiusPayload payload, FriendlyByteBuf buffer) {
        buffer.writeBlockPos(payload.pos);
        buffer.writeVarInt(payload.radius);
        buffer.writeVarInt(payload.redstoneMode);
    }

    public static void handle(SetEmitterRadiusPayload payload, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> ModNetworking.setEmitterRadius(payload, context.getSender()));
        context.setPacketHandled(true);
    }
}
