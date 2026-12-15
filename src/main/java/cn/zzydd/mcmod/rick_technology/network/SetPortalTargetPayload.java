package cn.zzydd.mcmod.rick_technology.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

public record SetPortalTargetPayload(InteractionHand hand, int x, int y, int z, ResourceLocation dimension,
                                     boolean horizontal, int sourcePortalDistance, int menuId, boolean automatic,int sequence,
                                     @javax.annotation.Nullable java.util.UUID waypoint, boolean keepWaypoint) {
    public SetPortalTargetPayload(InteractionHand hand,int x,int y,int z,ResourceLocation dimension,
                                  boolean horizontal,int distance,int menuId,boolean automatic,int sequence){
        this(hand,x,y,z,dimension,horizontal,distance,menuId,automatic,sequence,null,false);
    }
    public SetPortalTargetPayload(InteractionHand hand,int x,int y,int z,ResourceLocation dimension,
                                  boolean horizontal,int distance,int menuId,boolean automatic){
        this(hand,x,y,z,dimension,horizontal,distance,menuId,automatic,0);
    }
    public static SetPortalTargetPayload decode(FriendlyByteBuf buffer) {
        return new SetPortalTargetPayload(InteractionHand.values()[Math.max(0, Math.min(buffer.readVarInt(), 1))],
                buffer.readInt(), buffer.readInt(), buffer.readInt(), buffer.readResourceLocation(),
                buffer.readBoolean(), buffer.readVarInt(), buffer.readVarInt(), buffer.readBoolean(),buffer.readVarInt(),
                buffer.readBoolean()?buffer.readUUID():null, buffer.readBoolean());
    }

    public static void encode(SetPortalTargetPayload payload, FriendlyByteBuf buffer) {
        buffer.writeVarInt(payload.hand.ordinal());
        buffer.writeInt(payload.x);
        buffer.writeInt(payload.y);
        buffer.writeInt(payload.z);
        buffer.writeResourceLocation(payload.dimension);
        buffer.writeBoolean(payload.horizontal);
        buffer.writeVarInt(payload.sourcePortalDistance);
        buffer.writeVarInt(payload.menuId);
        buffer.writeBoolean(payload.automatic);
        buffer.writeVarInt(payload.sequence);
        buffer.writeBoolean(payload.waypoint!=null);
        if(payload.waypoint!=null)buffer.writeUUID(payload.waypoint);
        buffer.writeBoolean(payload.keepWaypoint);
    }

    public static void handle(SetPortalTargetPayload payload, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> {
            var player=context.getSender();
            ModNetworking.setTarget(payload,player);
            // Covers extension rejection and redirected coordinates as well as the native commit.
            if(player!=null && payload.sequence!=0)GearPackets.acknowledge(player,payload);
        });
        context.setPacketHandled(true);
    }
}
