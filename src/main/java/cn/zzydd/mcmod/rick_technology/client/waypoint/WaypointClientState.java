package cn.zzydd.mcmod.rick_technology.client.waypoint;

import cn.zzydd.mcmod.rick_technology.client.screen.PortalWaypointListScreen;
import cn.zzydd.mcmod.rick_technology.network.WaypointListPayload;
import net.minecraft.client.Minecraft;

public final class WaypointClientState {
    public static void receive(WaypointListPayload payload) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen instanceof PortalWaypointListScreen screen && screen.hand() == payload.hand()) {
            screen.acceptWaypoints(payload.maximum(), payload.sortMode(), payload.descending(), payload.waypoints());
        }
    }

    private WaypointClientState() {
    }
}
