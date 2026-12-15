package cn.zzydd.mcmod.rick_technology.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.UUID;
import java.util.function.Supplier;

public record ClosePortalPayload(UUID pair, boolean all, Action action) {
    public enum Action { TAP, HOLD, RELEASE }

    public ClosePortalPayload(UUID pair, boolean all) { this(pair, all, Action.TAP); }

    public static ClosePortalPayload decode(FriendlyByteBuf buffer) {
        return new ClosePortalPayload(buffer.readNullable(FriendlyByteBuf::readUUID), buffer.readBoolean(), buffer.readEnum(Action.class));
    }

    public static void encode(ClosePortalPayload payload, FriendlyByteBuf buffer) {
        buffer.writeNullable(payload.pair(), FriendlyByteBuf::writeUUID);
        buffer.writeBoolean(payload.all());
        buffer.writeEnum(payload.action());
    }

    public static void handle(ClosePortalPayload payload, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> ModNetworking.closePortal(payload, context.getSender()));
        context.setPacketHandled(true);
    }
}
