package cn.zzydd.mcmod.rick_technology.network;

import cn.zzydd.mcmod.rick_technology.client.render.PortalShotRenderer;
import cn.zzydd.mcmod.rick_technology.portal.PortalStyle;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** A presentation cue for an entrance already accepted by the server. */
public record PortalShotPacket(ResourceLocation dimension, Vec3 muzzle, Vec3 face, PortalStyle style, int flightTicks) {
    public void encode(FriendlyByteBuf buffer) {
        buffer.writeResourceLocation(dimension);
        writePoint(buffer, muzzle);
        writePoint(buffer, face);
        buffer.writeEnum(style);
        buffer.writeVarInt(flightTicks);
    }

    public static PortalShotPacket decode(FriendlyByteBuf buffer) {
        return new PortalShotPacket(buffer.readResourceLocation(), readPoint(buffer), readPoint(buffer),
                buffer.readEnum(PortalStyle.class), buffer.readVarInt());
    }

    public static void handle(PortalShotPacket packet, Supplier<NetworkEvent.Context> supplier) {
        var context = supplier.get();
        context.enqueueWork(() -> PortalShotRenderer.receive(packet));
        context.setPacketHandled(true);
    }

    private static void writePoint(FriendlyByteBuf buffer, Vec3 point) {
        buffer.writeDouble(point.x).writeDouble(point.y).writeDouble(point.z);
    }

    private static Vec3 readPoint(FriendlyByteBuf buffer) {
        return new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble());
    }
}
