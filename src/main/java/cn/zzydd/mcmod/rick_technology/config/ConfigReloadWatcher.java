package cn.zzydd.mcmod.rick_technology.config;

import cn.zzydd.mcmod.rick_technology.Diagnostics;
import com.electronwill.nightconfig.core.file.CommentedFileConfig;
import com.electronwill.nightconfig.toml.TomlParser;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.config.ModConfigEvent;

import java.io.IOException;
import java.nio.file.*;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/** NightConfig 3.6.4 ignores merged MODIFY events (count > 1) and atomic replacement.
 * Keep Forge's normal config lifecycle. Repair a missed notification only when the validated
 * file has different values from Forge's loaded file object after the editor has finished. */
final class ConfigReloadWatcher {
    private final IEventBus bus;
    private final ConcurrentHashMap<Path, ModConfig> files = new ConcurrentHashMap<>();

    static void register(Path directory, IEventBus bus) {
        var watcher = new ConfigReloadWatcher(bus);
        bus.addListener(watcher::loaded);
        bus.addListener(watcher::unloaded);
        try {
            WatchService service = directory.getFileSystem().newWatchService();
            try {
                directory.register(service, StandardWatchEventKinds.ENTRY_CREATE, StandardWatchEventKinds.ENTRY_MODIFY);
            } catch (IOException | RuntimeException error) {
                service.close();
                throw error;
            }
            Thread thread = new Thread(() -> watcher.run(service), "RickTechnology-config");
            thread.setDaemon(true);
            thread.start();
        } catch (IOException | RuntimeException error) {
            Diagnostics.error("Could not watch Rick Technology configs in {}", directory, error);
        }
    }

    private ConfigReloadWatcher(IEventBus bus) { this.bus = bus; }

    private void loaded(ModConfigEvent.Loading event) {
        ModConfig config = event.getConfig();
        if (config.getSpec() == ServerConfig.SPEC || config.getSpec() == PortalVisualConfig.SPEC)
            files.put(config.getFullPath().getFileName(), config);
    }

    private void unloaded(ModConfigEvent.Unloading event) {
        files.values().remove(event.getConfig());
    }

    private void run(WatchService service) {
        try (service) {
            while (true) {
                Set<Path> changed = new HashSet<>();
                WatchKey key = service.take();
                do {
                    for (var change : key.pollEvents()) {
                        if (change.kind() == StandardWatchEventKinds.OVERFLOW) changed.addAll(files.keySet());
                        else if (change.context() instanceof Path name && files.containsKey(name)) changed.add(name);
                    }
                    if (!key.reset()) return;
                    key = service.poll(250, TimeUnit.MILLISECONDS);
                } while (key != null);
                for (Path name : changed) refresh(files.get(name));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException | RuntimeException error) {
            Diagnostics.error("Rick Technology config directory watch failed", error);
        }
    }

    private void refresh(ModConfig config) {
        if (config == null || !(config.getConfigData() instanceof CommentedFileConfig live)) return;
        // Parse independently first: an invalid edit must not clear the live gameplay values.
        try (var reader = Files.newBufferedReader(live.getNioPath())) {
            var proposed = new TomlParser().parse(reader);
            if (proposed.valueMap().equals(live.valueMap())) return;
            live.load();
            ForgeConfigSpec spec = (ForgeConfigSpec) config.getSpec();
            spec.setConfig(live);
            bus.post(new ModConfigEvent.Reloading(config));
        } catch (IOException | RuntimeException error) {
            Diagnostics.error("Could not reload Rick Technology config {}", config.getFileName(), error);
        }
    }
}
