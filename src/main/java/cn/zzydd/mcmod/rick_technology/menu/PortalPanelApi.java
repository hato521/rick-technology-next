package cn.zzydd.mcmod.rick_technology.menu;

import java.util.TreeMap;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

/** Register during common setup on both sides. Stable ID order fixes network slot order across mods.
 * Each menu owns its synchronized values, and server-side actions must recheck that exact menu and gun. */
public final class PortalPanelApi {
    public interface Extension {
        void initialize(PortalGunMenu menu, Player player);
        default void synchronize(PortalGunMenu menu, ServerPlayer player) {}
    }
    private static final TreeMap<ResourceLocation, Extension> EXTENSIONS = new TreeMap<>();
    public static synchronized void register(ResourceLocation id, Extension extension) {
        if (EXTENSIONS.putIfAbsent(id, java.util.Objects.requireNonNull(extension)) != null)
            throw new IllegalArgumentException("Duplicate gun panel extension " + id);
    }
    static void initialize(PortalGunMenu menu, Player player) {
        EXTENSIONS.values().forEach(extension -> extension.initialize(menu, player));
    }
    static void synchronize(PortalGunMenu menu, ServerPlayer player) {
        EXTENSIONS.values().forEach(extension -> extension.synchronize(menu, player));
    }
    private PortalPanelApi() {}
}
