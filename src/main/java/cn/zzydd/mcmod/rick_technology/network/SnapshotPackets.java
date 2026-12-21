package cn.zzydd.mcmod.rick_technology.network;

import cn.zzydd.mcmod.rick_technology.client.snapshot.SnapshotClient;
import cn.zzydd.mcmod.rick_technology.snapshot.SnapshotServer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.*;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/** Server chooses both the owner and the file behind every upload. The client returns
 * only a short-lived receipt. Serverbound custom payloads must stay below 32 KiB. */
public final class SnapshotPackets {
    public static final int MAX_BYTES = 192 * 1024, PART = 24 * 1024;
    public static final int POINT=0, SOURCE=1, DESTINATION=2;
    public static final int TRACKED=1, ARRIVED=2, CLOSED=4, EVICTED=8, PEEK=16, INVALIDATE=-1, RESET_HISTORY=-2;
    public static final int STAGE=0, ACCEPT=1, CAPTURE=2, CANCEL=3;

    public record Query(UUID id, int kind) {}
    public record Photo(UUID id, int kind, int flags, byte[] jpeg) {}
    public record Shot(UUID token, int action, ResourceLocation dimension, Vec3 pos, Vec3 look, UUID arrivalPair) {
        public Shot(UUID token,int action,ResourceLocation dimension,Vec3 pos,Vec3 look) {
            this(token,action,dimension,pos,look,null);
        }
    }
    public record Upload(UUID token, int offset, int total, byte[] part) {}

    static int register(SimpleChannel channel, int id) {
        var up = Optional.of(NetworkDirection.PLAY_TO_SERVER);
        var down = Optional.of(NetworkDirection.PLAY_TO_CLIENT);
        channel.registerMessage(id++,Query.class,(m,b)->{ b.writeUUID(m.id); b.writeByte(m.kind); },
                b->new Query(b.readUUID(), b.readUnsignedByte()), SnapshotPackets::query, up);
        channel.registerMessage(id++,Photo.class,(m,b)->{
            b.writeUUID(m.id); b.writeByte(m.kind); b.writeByte(m.flags); b.writeByteArray(m.jpeg);
        }, b->new Photo(b.readUUID(),b.readUnsignedByte(),b.readByte(),b.readByteArray(MAX_BYTES)),
                SnapshotPackets::photo, down);
        channel.registerMessage(id++,Shot.class,(m,b)->{
            b.writeUUID(m.token); b.writeByte(m.action); b.writeResourceLocation(m.dimension);
            vector(b,m.pos); vector(b,m.look);
            // Optional tail for a physical arrival. Stage, accept and source keep their original wire format.
            if(m.arrivalPair!=null)b.writeUUID(m.arrivalPair);
        }, b->new Shot(b.readUUID(),b.readUnsignedByte(),b.readResourceLocation(),vector(b),vector(b),
                b.readableBytes()==16?b.readUUID():null),
                SnapshotPackets::shot,down);
        channel.registerMessage(id,Upload.class,(m,b)->{
            b.writeUUID(m.token); b.writeVarInt(m.offset); b.writeVarInt(m.total); b.writeByteArray(m.part);
        }, b->new Upload(b.readUUID(),b.readVarInt(),b.readVarInt(),b.readByteArray(PART)),
                SnapshotPackets::upload,up);
        return id+1;
    }
    private static void vector(FriendlyByteBuf b,Vec3 v) { b.writeDouble(v.x); b.writeDouble(v.y); b.writeDouble(v.z); }
    private static Vec3 vector(FriendlyByteBuf b) { return new Vec3(b.readDouble(),b.readDouble(),b.readDouble()); }

    private static void query(Query message,Supplier<NetworkEvent.Context> ctx) {
        var c=ctx.get();
        c.enqueueWork(()->SnapshotServer.query(c.getSender(),message));
        c.setPacketHandled(true);
    }
    private static void upload(Upload message,Supplier<NetworkEvent.Context> ctx) {
        var c=ctx.get();
        c.enqueueWork(()->SnapshotServer.upload(c.getSender(),message));
        c.setPacketHandled(true);
    }
    private static void photo(Photo message,Supplier<NetworkEvent.Context> ctx) {
        var c=ctx.get();
        c.enqueueWork(()->SnapshotClient.receive(message));
        c.setPacketHandled(true);
    }
    private static void shot(Shot message,Supplier<NetworkEvent.Context> ctx) {
        var c=ctx.get();
        c.enqueueWork(()->SnapshotClient.shoot(message));
        c.setPacketHandled(true);
    }
    public static void send(ServerPlayer player,Object payload) {
        ModNetworking.channel().send(PacketDistributor.PLAYER.with(()->player),payload);
    }
    private SnapshotPackets(){}
}
