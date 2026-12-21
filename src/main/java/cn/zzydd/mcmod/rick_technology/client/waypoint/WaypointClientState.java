package cn.zzydd.mcmod.rick_technology.client.waypoint;

import cn.zzydd.mcmod.rick_technology.client.screen.PortalWaypointListScreen;
import cn.zzydd.mcmod.rick_technology.client.screen.PortalHistoryDetailScreen;
import cn.zzydd.mcmod.rick_technology.client.screen.PortalHistoryScreen;
import cn.zzydd.mcmod.rick_technology.client.screen.PortalWaypointEditScreen;
import cn.zzydd.mcmod.rick_technology.network.HistoryBookmark;
import cn.zzydd.mcmod.rick_technology.network.WaypointListPayload;
import net.minecraft.client.Minecraft;

public final class WaypointClientState {
    public static void receive(WaypointListPayload payload) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen instanceof PortalWaypointListScreen screen && screen.hand() == payload.hand()) {
            screen.acceptWaypoints(payload.maximum(), payload.sortMode(), payload.descending(), payload.waypoints());
        } else if (minecraft.screen instanceof PortalHistoryScreen history && history.hand() == payload.hand()) {
            history.points().acceptWaypoints(payload.maximum(), payload.sortMode(), payload.descending(), payload.waypoints());
        } else if (minecraft.screen instanceof PortalHistoryDetailScreen detail) {
            detail.acceptWaypoints(payload);
        } else if (minecraft.screen instanceof PortalWaypointEditScreen editor) {
            editor.acceptWaypoints(payload);
        }
    }

    public static void receive(HistoryBookmark.Reply reply) {
        var page = Minecraft.getInstance().screen;
        if (page instanceof PortalWaypointEditScreen editor) editor.bookmarkResult(reply);
        else if (page instanceof PortalHistoryDetailScreen detail) detail.bookmarkResult(reply);
    }

    private WaypointClientState() {
    }
}
