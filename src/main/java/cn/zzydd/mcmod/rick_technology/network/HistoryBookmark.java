package cn.zzydd.mcmod.rick_technology.network;

import cn.zzydd.mcmod.rick_technology.Diagnostics;
import cn.zzydd.mcmod.rick_technology.client.waypoint.WaypointClientState;
import cn.zzydd.mcmod.rick_technology.config.ServerConfig;
import cn.zzydd.mcmod.rick_technology.history.PortalHistoryStore;
import cn.zzydd.mcmod.rick_technology.menu.PortalGunMenu;
import cn.zzydd.mcmod.rick_technology.snapshot.SnapshotServer;
import cn.zzydd.mcmod.rick_technology.waypoint.PortalWaypoint;
import cn.zzydd.mcmod.rick_technology.waypoint.PortalWaypointStore;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.Optional;
import java.util.UUID;

/** 菜单号与序号只负责确认哪一次编辑，照片归属由服务端的本人历史决定。 */
public final class HistoryBookmark {
    public record Request(int menu, int sequence, UUID history, boolean destination, WaypointMutationPayload draft) {}
    public record Reply(int menu, int sequence, Result result) {}
    public enum Result { SAVED, FULL, EXPIRED, REJECTED, BUSY, REMOVED }

    private int sequence;
    private WaypointMutationPayload submitting;
    private PortalWaypoint.Origin origin;
    private PortalWaypoint created;

    public int nextSequence() { return ++sequence; }

    public PortalWaypoint withOrigin(PortalWaypoint point) {
        var draft = submitting;
        if (draft == null || created != null || !point.name().equals(draft.name().trim())
                || !point.dimension().equals(draft.dimension()) || point.horizontal() != draft.horizontal()
                || point.x()!=draft.x() || point.y()!=draft.y() || point.z()!=draft.z()) return point;
        created = origin == null ? point : new PortalWaypoint(point.id(),point.name(),point.x(),point.y(),
                point.z(),point.dimension(),point.horizontal(),point.color(),point.createdAt(),origin);
        return created;
    }

    static int register(SimpleChannel channel, int id) {
        channel.registerMessage(id++, Request.class, (m,b) -> {
            b.writeVarInt(m.menu); b.writeVarInt(m.sequence);
            b.writeUUID(m.history); b.writeBoolean(m.destination);
            WaypointMutationPayload.encode(m.draft,b);
        }, b -> new Request(b.readVarInt(),b.readVarInt(),b.readUUID(),b.readBoolean(),
                WaypointMutationPayload.decode(b)), (m,ctx) -> {
            var c = ctx.get();
            c.enqueueWork(() -> handle(c.getSender(),m));
            c.setPacketHandled(true);
        }, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        channel.registerMessage(id, Reply.class, (m,b) -> {
            b.writeVarInt(m.menu); b.writeVarInt(m.sequence); b.writeEnum(m.result);
        }, b -> new Reply(b.readVarInt(),b.readVarInt(),b.readEnum(Result.class)), (m,ctx) -> {
            var c = ctx.get();
            c.enqueueWork(() -> WaypointClientState.receive(m));
            c.setPacketHandled(true);
        }, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        return id + 1;
    }

    private static void handle(ServerPlayer player, Request request) {
        if (player == null) return;
        Result result = Result.REJECTED;
        if (player.containerMenu instanceof PortalGunMenu menu && request.menu == menu.containerId
                && menu.hand() == request.draft.hand() && menu.stillValid(player)) {
            result = menu.bookmarks.save(player,request);
        }
        Diagnostics.debug("HISTORY_BOOKMARK player={} pair={} destination={} result={}",
                player.getUUID(),request.history,request.destination,result);
        SnapshotPackets.send(player,new Reply(request.menu,request.sequence,result));
    }

    private Result save(ServerPlayer player, Request request) {
        var draft = request.draft;
        if (submitting != null || request.sequence <= sequence) return Result.REJECTED;
        sequence = request.sequence;
        var end = PortalHistoryStore.endpoint(player,request.history,request.destination);
        if (end == null) return Result.EXPIRED;
        var source = new PortalWaypoint.Origin(request.history,request.destination);
        if (draft.action() == WaypointMutationPayload.Action.DELETE) {
            // 未经本次历史端点创建的同址点不归该按钮所有。失效重发也不能删除重新创建的点。
            boolean bound = PortalWaypointStore.get(player).stream().anyMatch(p -> draft.id().equals(p.id())
                    && source.equals(p.origin()) && p.matches(end));
            if (!bound) {
                ModNetworking.requestWaypoints(new WaypointListRequestPayload(draft.hand()),player);
                return Result.REJECTED;
            }
            ModNetworking.mutateWaypoint(draft,player);
            return PortalWaypointStore.get(player).stream().noneMatch(p -> draft.id().equals(p.id()))
                    ? Result.REMOVED : Result.REJECTED;
        }
        if (draft.action()!=WaypointMutationPayload.Action.CREATE
                || !WaypointMutationPayload.NEW_ID.equals(draft.id())) return Result.REJECTED;
        boolean same = end.dimension().equals(draft.dimension()) && end.horizontal() == draft.horizontal()
                && end.x() == draft.x() && end.y() == draft.y() && end.z() == draft.z();
        if (same && draft.capture() != null) return Result.REJECTED;
        if (same && !SnapshotServer.canInherit(player,request.history,request.destination)) return Result.BUSY;

        // 保留 mutateWaypoint 的菜单、边界和扩展拦截。主附属的休眠宇宙既不取票也不挂载。
        // 只有这次同步创建产生的回执有效，拒绝、异常及下一次请求不能沿用它。
        if (same && PortalWaypointStore.get(player).stream().anyMatch(p -> source.equals(p.origin()))) {
            ModNetworking.requestWaypoints(new WaypointListRequestPayload(draft.hand()),player);
            return Result.SAVED;
        }
        submitting = draft;
        origin = same ? source : null;
        try {
            ModNetworking.mutateWaypoint(draft,player);
            if (created == null) return PortalWaypointStore.get(player).size() >= ServerConfig.maxWaypointsPerPlayer()
                    ? Result.FULL : Result.REJECTED;
            if (same) SnapshotServer.inherit(player,request.history,request.destination,created.id());
            return Result.SAVED;
        } finally {
            submitting = null;
            origin = null;
            created = null;
        }
    }
}
