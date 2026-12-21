package cn.zzydd.mcmod.rick_technology.network;

import cn.zzydd.mcmod.rick_technology.client.screen.WaypointNoteScreen;
import cn.zzydd.mcmod.rick_technology.waypoint.PortalWaypoint;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.Optional;
import java.util.UUID;

public final class NotePackets {
    public enum Action { PRINT, SAVE, SELECT }
    // 草稿只用于生成预览。后续操作只认这次预览的服务端票号，不再接收坐标或图片。
    public record Draft(int menu, UUID key, WaypointMutationPayload fields) {}
    public record Request(int menu, UUID key, Action action, String name, int color) {}
    public record Preview(int menu, UUID ticket, UUID editor, ItemStack paper, String suggestion,
                          boolean existing, Component missing) {
        public boolean writing() { return !editor.equals(WaypointMutationPayload.NEW_ID); }
    }
    public record Reply(int menu, UUID key, boolean done, Component message, String suggestion, boolean missing) {
        public Reply(int menu, UUID key, boolean done, Component message, String suggestion) {
            this(menu,key,done,message,suggestion,false);
        }
    }

    static void register(SimpleChannel channel, int id) {
        channel.registerMessage(id++, Draft.class, (m,b) -> {
            b.writeVarInt(m.menu); b.writeUUID(m.key); WaypointMutationPayload.encode(m.fields,b);
        }, b -> new Draft(b.readVarInt(),b.readUUID(),WaypointMutationPayload.decode(b)), (m,ctx) -> {
            var c = ctx.get();
            c.enqueueWork(() -> NoteSession.preview(c.getSender(),m));
            c.setPacketHandled(true);
        },Optional.of(NetworkDirection.PLAY_TO_SERVER));
        channel.registerMessage(id++, Request.class, (m,b) -> {
            b.writeVarInt(m.menu); b.writeUUID(m.key); b.writeEnum(m.action);
            b.writeUtf(m.name,PortalWaypoint.MAX_NAME_LENGTH); b.writeVarInt(m.color);
        }, b -> new Request(b.readVarInt(),b.readUUID(),b.readEnum(Action.class),
                b.readUtf(PortalWaypoint.MAX_NAME_LENGTH),b.readVarInt()), (m,ctx) -> {
            var c = ctx.get();
            c.enqueueWork(() -> NoteSession.handle(c.getSender(),m));
            c.setPacketHandled(true);
        },Optional.of(NetworkDirection.PLAY_TO_SERVER));
        channel.registerMessage(id++, Preview.class, (m,b) -> {
            b.writeVarInt(m.menu); b.writeUUID(m.ticket); b.writeUUID(m.editor); b.writeItem(m.paper);
            b.writeUtf(m.suggestion,PortalWaypoint.MAX_NAME_LENGTH); b.writeBoolean(m.existing);
            b.writeBoolean(m.missing != null);
            if (m.missing != null) b.writeComponent(m.missing);
        }, b -> new Preview(b.readVarInt(),b.readUUID(),b.readUUID(),b.readItem(),
                b.readUtf(PortalWaypoint.MAX_NAME_LENGTH),b.readBoolean(),b.readBoolean()?b.readComponent():null), (m,ctx) -> {
            var c = ctx.get();
            c.enqueueWork(() -> WaypointNoteScreen.open(m));
            c.setPacketHandled(true);
        },Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        channel.registerMessage(id, Reply.class, (m,b) -> {
            b.writeVarInt(m.menu); b.writeUUID(m.key); b.writeBoolean(m.done);
            b.writeComponent(m.message); b.writeUtf(m.suggestion,PortalWaypoint.MAX_NAME_LENGTH); b.writeBoolean(m.missing);
        }, b -> new Reply(b.readVarInt(),b.readUUID(),b.readBoolean(),b.readComponent(),
                b.readUtf(PortalWaypoint.MAX_NAME_LENGTH),b.readBoolean()), (m,ctx) -> {
            var c = ctx.get();
            c.enqueueWork(() -> WaypointNoteScreen.reply(m));
            c.setPacketHandled(true);
        },Optional.of(NetworkDirection.PLAY_TO_CLIENT));
    }
    private NotePackets() {}
}
