package cn.zzydd.mcmod.rick_technology.client.history;

import cn.zzydd.mcmod.rick_technology.client.screen.PortalHistoryScreen;
import cn.zzydd.mcmod.rick_technology.network.PortalHistoryListPayload;
import net.minecraft.client.Minecraft;

public final class PortalHistoryClientState {
    public static void receive(PortalHistoryListPayload payload) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen instanceof PortalHistoryScreen screen && screen.hand() == payload.hand()) {
            screen.acceptPage(payload.offset(), payload.total(), payload.entries());
        }
    }

    private PortalHistoryClientState() {
    }
}
