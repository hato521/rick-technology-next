package cn.zzydd.mcmod.rick_technology.portal;

import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import cn.zzydd.mcmod.rick_technology.world.SubAetherInterference;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = RickPortalTechnology.MOD_ID)
public final class PortalServerLifecycleEvents {
    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        PortalPairService.beginServerShutdown(event.getServer());
        ModChunkTickets.clearServer(event.getServer());
        SubAetherInterference.clearServer(event.getServer());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        PortalPairService.finishServerShutdown(event.getServer());
    }

    private PortalServerLifecycleEvents() {
    }
}
