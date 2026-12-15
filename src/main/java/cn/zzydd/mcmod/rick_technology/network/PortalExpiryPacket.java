package cn.zzydd.mcmod.rick_technology.network;

import cn.zzydd.mcmod.rick_technology.client.gun.GunPortalCountdown;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Legacy owner-only deadline message. Current servers publish the selected page to each tracking client. */
public record PortalExpiryPacket(long deadline) {

    public void encode(FriendlyByteBuf buffer) { buffer.writeLong(deadline); }
    public static PortalExpiryPacket decode(FriendlyByteBuf buffer) { return new PortalExpiryPacket(buffer.readLong()); }

    public static void handle(PortalExpiryPacket packet, Supplier<NetworkEvent.Context> supplier) {
        var ctx = supplier.get();
        ctx.enqueueWork(() -> GunPortalCountdown.receive(packet.deadline()));
        ctx.setPacketHandled(true);
    }

    /** Updates the public hand snapshot after portal lifetimes advance. */
    public static void afterPortalTick(MinecraftServer server) {
        OwnedPortalsPacket.afterPortalTick(server);
        HeldGunDisplays.afterPortalTick(server);
    }
}
