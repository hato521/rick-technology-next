package cn.zzydd.mcmod.rick_technology.waypoint;

import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import cn.zzydd.mcmod.rick_technology.history.PortalHistoryStore;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = RickPortalTechnology.MOD_ID)
public final class PortalWaypointEvents {
    @SubscribeEvent
    public static void clonePlayer(PlayerEvent.Clone event) {
        if (event.getOriginal() instanceof ServerPlayer original && event.getEntity() instanceof ServerPlayer player) {
            PortalWaypointStore.copy(original, player);
            PlayerPortalTarget.copy(original, player);
            PortalHistoryStore.copy(original, player);
        }
    }

    private PortalWaypointEvents() {
    }
}
