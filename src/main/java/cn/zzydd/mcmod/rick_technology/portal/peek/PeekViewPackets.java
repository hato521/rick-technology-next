package cn.zzydd.mcmod.rick_technology.portal.peek;

import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import cn.zzydd.mcmod.rick_technology.client.peek.PortalPeekClient;
import cn.zzydd.mcmod.rick_technology.network.PortalVisualPacket;
import cn.zzydd.mcmod.rick_technology.portal.PortalPeek;
import io.netty.buffer.Unpooled;
import net.minecraft.core.Direction;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundCustomPayloadPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Function;

public final class PeekViewPackets {
    private static final String VERSION = "4";
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            RickPortalTechnology.id("peek_view"), () -> VERSION, VERSION::equals, VERSION::equals);
    public static final int CHUNK_FRAGMENT = 480 * 1024;
    public static final int PACKET_LIMIT = 4 * 1024 * 1024;

    private PeekViewPackets() {}

    /** Forge 47 uses discriminant zero on fml:play for its ordinary entity spawn packets. */
    public static boolean isForgeSpawn(ClientboundCustomPayloadPacket packet) {
        var name = packet.getIdentifier();
        if (!"fml".equals(name.getNamespace()) || !"play".equals(name.getPath())) return false;
        FriendlyByteBuf data = packet.getData();
        try {
            return data.isReadable() && data.readVarInt() == 0;
        } finally {
            data.release();
        }
    }

    static void register() {
        client(0, Begin.class, Begin::write, Begin::read);
        client(1, Frame.class, Frame::write, Frame::read);
        client(2, End.class, (p, b) -> b.writeUUID(p.session()), b -> new End(b.readUUID()));
        client(3, Data.class, Data::write, Data::read);
        client(4, Sync.class, Sync::write, Sync::read);
        client(5, Body.class, Body::write, Body::read);
        client(6, Spring.class, Spring::write, Spring::read);
        CHANNEL.messageBuilder(Ack.class, 7, NetworkDirection.PLAY_TO_SERVER)
                .encoder((p, b) -> b.writeUUID(p.session()).writeBoolean(p.nativeView()))
                .decoder(b -> new Ack(b.readUUID(), b.readBoolean()))
                .consumerMainThread((p, ctx) -> {
                    ServerPlayer viewer = ctx.get().getSender();
                    if (viewer != null) PortalPeekView.ready(viewer, p.session(), p.nativeView());
                }).add();
        CHANNEL.messageBuilder(NativeMiss.class, 8, NetworkDirection.PLAY_TO_SERVER)
                .encoder((p, b) -> b.writeUUID(p.session()))
                .decoder(b -> new NativeMiss(b.readUUID()))
                .consumerMainThread((p, ctx) -> {
                    ServerPlayer viewer = ctx.get().getSender();
                    if (viewer != null) PortalPeekView.nativeMiss(viewer, p.session());
                }).add();
    }

    private static <T> void client(int index, Class<T> type, BiConsumer<T, FriendlyByteBuf> write,
                                   Function<FriendlyByteBuf, T> read) {
        CHANNEL.messageBuilder(type, index, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(write).decoder(read)
                .consumerMainThread((p, ctx) -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                        () -> () -> PortalPeekClient.receive(p))).add();
    }

    public static void send(ServerPlayer viewer, Object packet) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> viewer), packet);
    }

    public static void trackers(net.minecraft.world.entity.Entity entity, Object packet) {
        CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> entity), packet);
    }

    public static void ready(UUID session, boolean nativeView) {
        CHANNEL.sendToServer(new Ack(session, nativeView));
    }

    public static void nativeMiss(UUID session) { CHANNEL.sendToServer(new NativeMiss(session)); }

    static boolean forward(ServerPlayer viewer, UUID session, Packet<?> packet) {
        int type = ConnectionProtocol.PLAY.getPacketId(PacketFlow.CLIENTBOUND, packet);
        if (type < 0) return false;
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            packet.write(buffer);
            int size = buffer.readableBytes();
            if (size > PACKET_LIMIT) return false;
            do {
                int begin = buffer.readerIndex();
                int length = Math.min(buffer.readableBytes(), CHUNK_FRAGMENT);
                byte[] part = new byte[length];
                buffer.readBytes(part);
                send(viewer, new Data(session, type, size, begin, part));
            } while (buffer.isReadable());
            return true;
        } finally {
            buffer.release();
        }
    }

    public record Begin(UUID session, ResourceLocation dimension, ResourceLocation type, UUID target,
                        long seed, boolean debug, boolean flat, int chunkX, int chunkZ, int radius, boolean nativeView, Frame frame) {
        void write(FriendlyByteBuf b) {
            b.writeUUID(session).writeResourceLocation(dimension).writeResourceLocation(type).writeUUID(target);
            b.writeLong(seed).writeBoolean(debug).writeBoolean(flat);
            b.writeInt(chunkX).writeInt(chunkZ).writeByte(radius).writeBoolean(nativeView);
            frame.write(b);
        }
        static Begin read(FriendlyByteBuf b) {
            return new Begin(b.readUUID(), b.readResourceLocation(), b.readResourceLocation(), b.readUUID(),
                    b.readLong(), b.readBoolean(), b.readBoolean(), b.readInt(), b.readInt(), b.readUnsignedByte(), b.readBoolean(), Frame.read(b));
        }
    }

    public record Frame(UUID session, Vec3 eye, Vec3 look, Vec3 portal, Direction exitNormal,
                        Vec3 axisX, Vec3 axisY, Vec3 axisZ, boolean ready) {
        static Frame of(PortalPeek.Session s) {
            return new Frame(s.id(), s.eye(), s.look(), s.target().position(),
                    Direction.getNearest(s.exitNormal().x, s.exitNormal().y, s.exitNormal().z),
                    s.mapDirection(new Vec3(1, 0, 0)), s.mapDirection(new Vec3(0, 1, 0)),
                    s.mapDirection(new Vec3(0, 0, 1)), s.viewReady());
        }
        void write(FriendlyByteBuf b) {
            b.writeUUID(session);
            vec(b, eye); vec(b, look); vec(b, portal);
            b.writeEnum(exitNormal);
            vec(b, axisX); vec(b, axisY); vec(b, axisZ);
            b.writeBoolean(ready);
        }
        static Frame read(FriendlyByteBuf b) {
            return new Frame(b.readUUID(), vec(b), vec(b), vec(b), b.readEnum(Direction.class),
                    vec(b), vec(b), vec(b), b.readBoolean());
        }
        public Vec3 map(Vec3 direction) {
            return axisX.scale(direction.x).add(axisY.scale(direction.y)).add(axisZ.scale(direction.z));
        }
    }

    public record Sync(UUID session, long gameTime, long dayTime, float rain, float thunder) {
        void write(FriendlyByteBuf b) {
            b.writeUUID(session).writeLong(gameTime).writeLong(dayTime).writeFloat(rain).writeFloat(thunder);
        }
        static Sync read(FriendlyByteBuf b) {
            return new Sync(b.readUUID(), b.readLong(), b.readLong(), b.readFloat(), b.readFloat());
        }
    }

    public record End(UUID session) {}
    private record Ack(UUID session, boolean nativeView) {}
    private record NativeMiss(UUID session) {}
    public record Data(UUID session, int type, int size, int offset, byte[] bytes) {
        void write(FriendlyByteBuf b) {
            b.writeUUID(session).writeVarInt(type).writeVarInt(size).writeVarInt(offset).writeByteArray(bytes);
        }
        static Data read(FriendlyByteBuf b) {
            return new Data(b.readUUID(), b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readByteArray(CHUNK_FRAGMENT));
        }
    }

    public record Body(UUID session, UUID player, boolean hidden) {
        void write(FriendlyByteBuf b) { b.writeUUID(session).writeUUID(player).writeBoolean(hidden); }
        static Body read(FriendlyByteBuf b) { return new Body(b.readUUID(), b.readUUID(), b.readBoolean()); }
    }

    public record Spring(UUID session, UUID portal, PortalVisualPacket.Pressure pressure,
                         boolean held, boolean outlet, float stroke, int headEntityId, int faceEntityId) {
        void write(FriendlyByteBuf b) {
            b.writeUUID(session).writeUUID(portal).writeFloat(pressure.x()).writeFloat(pressure.y())
                    .writeByte(pressure.sign()).writeBoolean(held).writeBoolean(outlet).writeFloat(stroke);
            b.writeVarInt(headEntityId).writeVarInt(faceEntityId);
        }
        static Spring read(FriendlyByteBuf b) {
            UUID session = b.readUUID(), portal = b.readUUID();
            return new Spring(session, portal, new PortalVisualPacket.Pressure(b.readFloat(), b.readFloat(), b.readByte()),
                    b.readBoolean(), b.readBoolean(), b.readFloat(), b.readVarInt(), b.readVarInt());
        }
    }

    private static void vec(FriendlyByteBuf b, Vec3 v) { b.writeDouble(v.x).writeDouble(v.y).writeDouble(v.z); }
    private static Vec3 vec(FriendlyByteBuf b) { return new Vec3(b.readDouble(), b.readDouble(), b.readDouble()); }
}
