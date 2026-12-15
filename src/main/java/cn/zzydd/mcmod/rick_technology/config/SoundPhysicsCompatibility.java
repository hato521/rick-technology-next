package cn.zzydd.mcmod.rick_technology.config;

import com.electronwill.nightconfig.core.io.ParsingException;
import com.electronwill.nightconfig.toml.TomlParser;
import net.minecraftforge.fml.loading.FMLLoader;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.IOException;
import java.nio.file.Files;

/** The Mixin bootstrap runs before Forge has loaded the client config spec. Read the same key once. */
public final class SoundPhysicsCompatibility {
    public static final String KEY = "compatibility.soundPhysicsPortals";
    public static final String VERSION = "1.20.1-1.5.1";

    private SoundPhysicsCompatibility() {}

    public static boolean available() {
        var mods = FMLLoader.getLoadingModList();
        var file = mods == null ? null : mods.getModFileById("sound_physics_remastered");
        return file != null && file.getMods().stream().anyMatch(mod ->
                mod.getModId().equals("sound_physics_remastered") && VERSION.equals(mod.getVersion().toString()));
    }

    public static boolean loadAtStartup() {
        if (!available()) return false;
        var file = FMLPaths.CONFIGDIR.get().resolve("rick_technology/client.toml");
        if (!Files.isRegularFile(file)) return false;
        try (var reader = Files.newBufferedReader(file)) {
            return Boolean.TRUE.equals(new TomlParser().parse(reader).get(KEY));
        } catch (IOException | ParsingException invalid) {
            return false;
        }
    }
}
