package cn.zzydd.mcmod.rick_technology.network;

import cn.zzydd.mcmod.rick_technology.logging.RecordingSession;
import net.minecraft.client.Minecraft;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;
import java.util.Optional;
import java.util.WeakHashMap;
import java.util.function.Supplier;

public final class RecordingPacket {
    private record Change(boolean start) {}
    private record Status(int state) {}
    private static int clientState;
    // Only connected menu viewers need updates. State conveys ownership relative to the recipient.
    private static final WeakHashMap<ServerPlayer, Integer> LAST = new WeakHashMap<>();

    static int register(SimpleChannel channel, int id) {
        channel.registerMessage(id++, Change.class, (p,b) -> b.writeBoolean(p.start()),
                b -> new Change(b.readBoolean()), RecordingPacket::change, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        channel.registerMessage(id++, Status.class, (p,b) -> b.writeByte(p.state()),
                b -> new Status(b.readByte()), RecordingPacket::receive, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        return id;
    }

    private static void change(Change msg, Supplier<NetworkEvent.Context> ctx) {
        var context = ctx.get();
        context.enqueueWork(() -> RecordingSession.change(context.getSender(), msg.start()));
        context.setPacketHandled(true);
    }

    private static void receive(Status msg, Supplier<NetworkEvent.Context> ctx) {
        var context = ctx.get();
        context.enqueueWork(() -> clientState = msg.state());
        context.setPacketHandled(true);
    }

    public static void sync(ServerPlayer player) {
        int state = RecordingSession.admin(player) ? RecordingSession.state(player) : 0;
        if (java.util.Objects.equals(LAST.put(player, state), state)) return;
        ModNetworking.channel().send(PacketDistributor.PLAYER.with(() -> player), new Status(state));
    }

    public static int clientState() { return clientState; }

    public static void toggle() {
        if (clientState != 2) ModNetworking.channel().sendToServer(new Change(clientState == 0));
    }

    public static boolean canOpenFolder() {
        var game = Minecraft.getInstance();
        var server = game.getSingleplayerServer();
        return server != null && game.player != null && server.isSingleplayerOwner(game.player.getGameProfile());
    }

    public static void openFolder() {
        if (canOpenFolder()) net.minecraft.Util.getPlatform().openFile(RecordingSession.directory().toFile());
    }
    private RecordingPacket() {}
}
