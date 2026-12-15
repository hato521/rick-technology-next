package cn.zzydd.mcmod.rick_technology.network;

import cn.zzydd.mcmod.rick_technology.waypoint.WaypointSortMode;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.InteractionHand;
import net.minecraftforge.network.NetworkEvent;

import java.util.UUID;
import java.util.function.Supplier;

public record WaypointOrderPayload(Action action, InteractionHand hand, UUID id,
                                   WaypointSortMode sortMode, boolean descending, UUID before) {
    public WaypointOrderPayload(Action action, InteractionHand hand, UUID id, WaypointSortMode sortMode, boolean descending) {
        this(action, hand, id, sortMode, descending, null);
    }
    public enum Action { MOVE_UP, MOVE_DOWN, SET_SORT, PLACE }

    public static WaypointOrderPayload decode(FriendlyByteBuf buffer) {
        Action action = buffer.readEnum(Action.class);
        return new WaypointOrderPayload(action,
                InteractionHand.values()[Math.max(0, Math.min(buffer.readVarInt(), 1))], buffer.readUUID(),
                WaypointSortMode.byId(buffer.readVarInt()), buffer.readBoolean(),
                action == Action.PLACE ? buffer.readNullable(FriendlyByteBuf::readUUID) : null);
    }

    public static void encode(WaypointOrderPayload payload, FriendlyByteBuf buffer) {
        buffer.writeVarInt(payload.action.ordinal());
        buffer.writeVarInt(payload.hand.ordinal());
        buffer.writeUUID(payload.id);
        buffer.writeVarInt(payload.sortMode.ordinal());
        buffer.writeBoolean(payload.descending);
        if (payload.action == Action.PLACE) buffer.writeNullable(payload.before, FriendlyByteBuf::writeUUID);
    }

    public static void handle(WaypointOrderPayload payload, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> ModNetworking.orderWaypoint(payload, context.getSender()));
        context.setPacketHandled(true);
    }
}
