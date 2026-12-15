package cn.zzydd.mcmod.rick_technology.client;

import cn.zzydd.mcmod.rick_technology.client.screen.PortalGunScreen;
import cn.zzydd.mcmod.rick_technology.network.RandomPortalTargetPayload;
import net.minecraft.client.Minecraft;

public final class PortalGunClientState {
    public static void receive(RandomPortalTargetPayload payload) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen instanceof PortalGunScreen screen && screen.hand() == payload.hand()) screen.acceptRandomTarget(payload);
    }

    private PortalGunClientState() {
    }
}
