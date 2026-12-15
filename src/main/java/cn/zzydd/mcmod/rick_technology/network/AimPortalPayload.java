package cn.zzydd.mcmod.rick_technology.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;
import java.util.UUID;
import java.util.function.Supplier;

/** A change of aimed pair only affects the green gun page shown to nearby observers. */
public record AimPortalPayload(UUID pair) {
    public void encode(FriendlyByteBuf buffer) { buffer.writeNullable(pair, FriendlyByteBuf::writeUUID); }
    public static AimPortalPayload decode(FriendlyByteBuf buffer) {
        return new AimPortalPayload(buffer.readNullable(FriendlyByteBuf::readUUID));
    }
    public static void handle(AimPortalPayload packet, Supplier<NetworkEvent.Context> supplied) {
        var context = supplied.get();
        context.enqueueWork(() -> {
            if (context.getSender() != null) HeldGunDisplays.aimed(context.getSender(), packet.pair());
        });
        context.setPacketHandled(true);
    }
}
