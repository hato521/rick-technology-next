package cn.zzydd.mcmod.rick_technology.network;

import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import cn.zzydd.mcmod.rick_technology.client.peek.PortalPeekControls;
import cn.zzydd.mcmod.rick_technology.portal.PortalPeek;
import cn.zzydd.mcmod.rick_technology.portal.PortalPeekContact.Lens;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.UUID;

/** Raw key edges travel independently of vanilla movement. The server still owns position and admission. */
public final class PortalPeekInput {
    private static final String PROTOCOL = "2";
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(RickPortalTechnology.id("peek_input"),
            () -> PROTOCOL, PROTOCOL::equals, PROTOCOL::equals);

    static {
        CHANNEL.messageBuilder(Keys.class, 0, NetworkDirection.PLAY_TO_SERVER)
                .encoder((message, buf) -> buf.writeByte(message.flags()).writeFloat((float)message.lens().fov())
                        .writeFloat((float)message.lens().aspect()))
                .decoder(buf -> new Keys(buf.readUnsignedByte(), new Lens(buf.readFloat(), buf.readFloat())))
                .consumerMainThread((message, context) -> {
                    ServerPlayer sender = context.get().getSender();
                    if (sender != null) PortalPeek.input(sender, message.flags(), message.lens());
                }).add();
        CHANNEL.messageBuilder(Contact.class, 1, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(Contact::write).decoder(Contact::read)
                .consumerMainThread((message, context) ->
                        PortalPeekControls.receive(message.id(), message.portalId(), message.front(), message.wall())).add();
    }

    private record Keys(int flags, Lens lens) {}

    private record Contact(UUID id, int portalId, boolean front, boolean wall) {
        private void write(FriendlyByteBuf buffer) {
            buffer.writeUUID(id);
            buffer.writeVarInt(portalId);
            buffer.writeBoolean(front);
            buffer.writeBoolean(wall);
        }

        private static Contact read(FriendlyByteBuf buffer) {
            return new Contact(buffer.readUUID(), buffer.readVarInt(), buffer.readBoolean(), buffer.readBoolean());
        }
    }

    private PortalPeekInput() {}

    public static void register() { /* static initialization during mod loading */ }

    public static void sendKeys(int flags, Lens lens) { CHANNEL.sendToServer(new Keys(flags, lens)); }

    public static void contact(ServerPlayer player, UUID id, int portalId, boolean front, boolean wall) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new Contact(id, portalId, front, wall));
    }
}
