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
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** The logical server owns the recording. Its physical process supplies one sink per installed participant. */
@Mod.EventBusSubscriber(modid = RickPortalTechnology.MOD_ID)
public final class RecordingSession {
    public interface Sink {
        void start(Path file) throws IOException;
        void stop();
    }

    private static final Map<String, Sink> SINKS = new LinkedHashMap<>();
    private static UUID owner;

    public static synchronized void register(String modId, Sink sink) {
        SINKS.put(modId, sink);
    }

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
                for (var sink : SINKS.entrySet()) {
                    sink.getValue().start(directory().resolve("recording-" + id + "-" + sink.getKey() + ".log"));
                }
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
        for (Sink sink : SINKS.values()) sink.stop();
        owner = null;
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
