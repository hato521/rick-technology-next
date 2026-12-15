package cn.zzydd.mcmod.rick_technology.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

public record EmitterSettingsAppliedPayload(BlockPos pos, int radius, int redstoneMode) {
    public static EmitterSettingsAppliedPayload decode(FriendlyByteBuf buffer) {
        return new EmitterSettingsAppliedPayload(buffer.readBlockPos(), buffer.readVarInt(), buffer.readVarInt());
    }

    public static void encode(EmitterSettingsAppliedPayload payload, FriendlyByteBuf buffer) {
        buffer.writeBlockPos(payload.pos());
        buffer.writeVarInt(payload.radius());
        buffer.writeVarInt(payload.redstoneMode());
    }

    public static void handle(EmitterSettingsAppliedPayload payload, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> ModNetworking.receiveEmitterSettings(payload));
        context.setPacketHandled(true);
    }
}
