package cn.zzydd.mcmod.rick_technology.logging;

import cn.zzydd.mcmod.rick_technology.Diagnostics;
import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import cn.zzydd.mcmod.rick_technology.menu.PortalGunMenu;
import cn.zzydd.mcmod.rick_technology.network.RecordingPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.IOException;
import java.nio.file.Path;
import java.util.UUID;

/** The logical server owns the recording. All registered sources share one local timeline. */
@Mod.EventBusSubscriber(modid = RickPortalTechnology.MOD_ID)
public final class RecordingSession {
    private static UUID owner;

    public static Path directory() {
        return FMLPaths.CONFIGDIR.get().resolve("rick_technology").resolve("log");
    }

    public static boolean admin(ServerPlayer player) {
        return player.hasPermissions(2) || player.server.isSingleplayerOwner(player.getGameProfile());
    }

    public static int state(ServerPlayer player) {
        return owner == null ? 0 : owner.equals(player.getUUID()) ? 1 : 2;
    }

    public static void change(ServerPlayer player, boolean start) {
        if (player == null || !admin(player) || !(player.containerMenu instanceof PortalGunMenu menu)
                || !menu.stillValid(player)) return;
        if (start && owner == null) {
            String id = UUID.randomUUID().toString();
            try {
                Diagnostics.startRecording(directory().resolve("recording-" + id + ".log"));
                owner = player.getUUID();
            } catch (IOException | RuntimeException failure) {
                stop();
                Diagnostics.error("Could not start diagnostic recording {}", id, failure);
            }
        } else if (!start && player.getUUID().equals(owner)) {
            stop();
        }
        for (var viewer : player.server.getPlayerList().getPlayers()) RecordingPacket.sync(viewer);
    }

    private static void stop() {
        try { Diagnostics.stopRecording(); }
        finally { owner = null; }
    }

    @SubscribeEvent public static void disconnected(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && player.getUUID().equals(owner)) {
            stop();
            for (var viewer : player.server.getPlayerList().getPlayers()) {
                if (viewer != player) RecordingPacket.sync(viewer);
            }
        }
    }

    @SubscribeEvent public static void stopped(ServerStoppedEvent event) {
        if (owner != null) stop();
    }

    private RecordingSession() {}
}
