package cn.zzydd.mcmod.rick_technology.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Forge 1.20.1 menus cannot carry extra data through the menu-open packet
 * (ClientboundOpenScreenPacket has no buffer). The server sends this packet
 * immediately after opening a block-entity menu so the client-side menu can
 * fill in the position and tier it cannot infer on its own. Packet ordering
 * guarantees it is processed after the menu itself is created.
 */
public record MenuOpenDataPayload(int handOrdinal, BlockPos pos, int tier, int radius, int redstoneMode) {
    public static MenuOpenDataPayload decode(FriendlyByteBuf buffer) {
        return new MenuOpenDataPayload(buffer.readVarInt(), buffer.readBlockPos(),
                buffer.readVarInt(), buffer.readVarInt(), buffer.readVarInt());
    }

    public static void encode(MenuOpenDataPayload payload, FriendlyByteBuf buffer) {
        buffer.writeVarInt(payload.handOrdinal);
        buffer.writeBlockPos(payload.pos);
        buffer.writeVarInt(payload.tier);
        buffer.writeVarInt(payload.radius);
        buffer.writeVarInt(payload.redstoneMode);
    }

    public static void handle(MenuOpenDataPayload payload, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> ModNetworking.receiveMenuOpen(payload));
        context.setPacketHandled(true);
    }
}
