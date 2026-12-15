package cn.zzydd.mcmod.rick_technology.api;

import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.eventbus.api.Event;

/** Posted on the server after the player's waypoint or portal history entries have been saved. */
public final class PortalReferencesChanged extends Event {
    public final ServerPlayer player;

    public PortalReferencesChanged(ServerPlayer player) {
        this.player = player;
    }
}
