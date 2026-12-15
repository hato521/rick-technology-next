package cn.zzydd.mcmod.rick_technology.network;

import cn.zzydd.mcmod.rick_technology.client.PortalTransitClient;
import cn.zzydd.mcmod.rick_technology.portal.PortalStyle;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkEvent;

import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/** One visual event may have two endpoint audiences. Its ID survives both deliveries and late tracking. */
public record PortalVisualPacket(UUID id, int age, PortalStyle style, int color, boolean contact, boolean simple,
                                List<UUID> actors, Face source, Face destination) {
    public PortalVisualPacket(UUID id, int age, PortalStyle style, boolean contact, boolean simple,
                              List<UUID> actors, Face source, Face destination) {
        this(id, age, style, style.color(), contact, simple, actors, source, destination);
    }
    /** Door-local coordinates in quad radii, with the sign measured along the rendered normal. */
    public record Pressure(float x, float y, int sign) {
        public static final Pressure NONE = new Pressure(0, 0, 0);
    }
    public record Face(UUID id, ResourceLocation dimension, Vec3 position, Pressure pressure) {
        public Face(UUID id, ResourceLocation dimension, Vec3 position) {
            this(id, dimension, position, Pressure.NONE);
        }
        public static Face of(Entity portal) {
            return new Face(portal.getUUID(), portal.level().dimension().location(), portal.position());
        }
        private void write(FriendlyByteBuf b) {
            b.writeUUID(id); b.writeResourceLocation(dimension);
            b.writeDouble(position.x); b.writeDouble(position.y); b.writeDouble(position.z);
            b.writeByte(pressure.sign());
            if (pressure.sign() != 0) b.writeFloat(pressure.x()).writeFloat(pressure.y());
        }
        private static Face read(FriendlyByteBuf b) {
            UUID id = b.readUUID();
            ResourceLocation dimension = b.readResourceLocation();
            Vec3 position = new Vec3(b.readDouble(), b.readDouble(), b.readDouble());
            int sign = b.readByte();
            Pressure pressure = sign == 0 ? Pressure.NONE : new Pressure(b.readFloat(), b.readFloat(), sign);
            return new Face(id, dimension, position, pressure);
        }
    }
    public void encode(FriendlyByteBuf b) {
        b.writeUUID(id); b.writeVarInt(age); b.writeEnum(style); b.writeInt(color);
        b.writeBoolean(contact); b.writeBoolean(simple); b.writeCollection(actors, FriendlyByteBuf::writeUUID);
        source.write(b); destination.write(b);
    }
    public static PortalVisualPacket decode(FriendlyByteBuf b) {
        return new PortalVisualPacket(b.readUUID(), b.readVarInt(), b.readEnum(PortalStyle.class), b.readInt(), b.readBoolean(),
                b.readBoolean(), b.readList(FriendlyByteBuf::readUUID), Face.read(b), Face.read(b));
    }
    public static void handle(PortalVisualPacket packet, Supplier<NetworkEvent.Context> supplied) {
        var context = supplied.get();
        context.enqueueWork(() -> PortalTransitClient.receive(packet));
        context.setPacketHandled(true);
    }
    public PortalVisualPacket aged(int ticks) {
        return new PortalVisualPacket(id, ticks, style, color, contact, simple, actors, source, destination);
    }
}
