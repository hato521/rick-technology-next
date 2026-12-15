package cn.zzydd.mcmod.rick_technology.config;

import cn.zzydd.mcmod.rick_technology.Diagnostics;
import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import cn.zzydd.mcmod.rick_technology.network.ModNetworking;
import cn.zzydd.mcmod.rick_technology.portal.PortalPairService;
import com.electronwill.nightconfig.core.Config;
import com.electronwill.nightconfig.core.UnmodifiableConfig;
import com.electronwill.nightconfig.toml.TomlParser;
import com.electronwill.nightconfig.toml.TomlWriter;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.config.ModConfigEvent;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.server.ServerLifecycleHooks;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.function.Supplier;

public final class BaseConfiguration {
    private static PortalVisualConfig.Mode previousVisual;
    @SuppressWarnings("removal")
    public static void register(IEventBus bus) {
        var root = FMLPaths.CONFIGDIR.get().resolve(RickPortalTechnology.MOD_ID);
        try {
            Files.createDirectories(root);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot create the Rick Technology config directory " + root, e);
        }
        Diagnostics.initialize(root.resolve("log"), FMLEnvironment.dist == Dist.CLIENT ? "client" : "server");
        if (FMLEnvironment.dist == Dist.CLIENT) previousVisual = readPreviousVisual(root);
        ConfigReloadWatcher.register(root, bus);
        bus.addListener(BaseConfiguration::loaded);
        bus.addListener(BaseConfiguration::reloaded);
        var context = ModLoadingContext.get();
        context.registerConfig(ModConfig.Type.COMMON, ServerConfig.SPEC, "rick_technology/common.toml");
        if (FMLEnvironment.dist == Dist.CLIENT) context.registerConfig(ModConfig.Type.CLIENT, PortalVisualConfig.SPEC, "rick_technology/client.toml");
        MinecraftForge.EVENT_BUS.addListener(BaseConfiguration::login);
    }

    // LEGACY_COMMON_CLIENT_VISUAL: check before Forge corrects a missing field to FULL.
    private static PortalVisualConfig.Mode readPreviousVisual(java.nio.file.Path root){
        var legacy=root.resolve("client.toml");
        
        try{
            var common=root.resolve("common.toml");
            if(Files.exists(legacy))try(var reader=Files.newBufferedReader(legacy)){
                if(new TomlParser().parse(reader).contains("portalTransitEffects"))return null;
            }
            if (!Files.isRegularFile(common)) return null;
            try(var reader=Files.newBufferedReader(common)){
                Object value=new TomlParser().parse(reader).get("client.portalTransitEffects");
                return value instanceof String mode?PortalVisualConfig.Mode.valueOf(mode.toUpperCase(java.util.Locale.ROOT)):null;
            }
        }catch(IOException | RuntimeException ex){
            Diagnostics.warn("Could not import previous local portal visual setting: {}",ex.toString());
            return null;
        }
    }

    private static void loaded(ModConfigEvent.Loading event) {
        if (event.getConfig().getSpec() == PortalVisualConfig.SPEC) {
            if (previousVisual != null) {
                PortalVisualConfig.TRANSIT.set(previousVisual);
                previousVisual = null;
                PortalVisualConfig.SPEC.save();
                Diagnostics.debug("LEGACY_COMMON_CLIENT_VISUAL imported");
            }
            PortalVisualConfig.refresh();
        }
        if (event.getConfig().getSpec() == ServerConfig.SPEC) {
            Diagnostics.setDebug(ServerConfig.localDebug());
            Diagnostics.info("CONFIG_LOADED file={}", event.getConfig().getFileName());
        }
    }

    private static void reloaded(ModConfigEvent.Reloading event) {
        if (event.getConfig().getSpec() == PortalVisualConfig.SPEC) PortalVisualConfig.refresh();
        if (event.getConfig().getSpec() != ServerConfig.SPEC) return;
        Diagnostics.setDebug(ServerConfig.localDebug());
        Diagnostics.info("CONFIG_RELOADED file={}", event.getConfig().getFileName());
        var server = ServerLifecycleHooks.getCurrentServer();
        if (server != null) server.execute(() -> {
            PortalPairService.applyConfiguredLimits(server);
            var settings = snapshot();
            for (var player : server.getPlayerList().getPlayers()) send(player, settings);
        });
    }

    private static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && !p.connection.connection.isMemoryConnection())
            send(p, snapshot());
    }

    private static void send(ServerPlayer p, Snapshot settings) {
        ModNetworking.channel().send(PacketDistributor.PLAYER.with(() -> p), settings);
    }

    static void broadcast(net.minecraft.server.MinecraftServer server) {
        var settings = snapshot();
        for (var player : server.getPlayerList().getPlayers()) send(player, settings);
    }

    // Serialize the gameplay schema only. Comments, unrecognized user keys and the local log
    // switch never leave the machine. Remote values last for this connection only.
    private static Snapshot snapshot() {
        Config config = Config.inMemoryUniversal();
        writeSection(ServerConfig.SPEC.getValues(), config);
        return new Snapshot(new TomlWriter().writeToString(config));
    }

    private static void writeSection(UnmodifiableConfig values, Config out) {
        for (var entry : values.entrySet()) {
            if(entry.getKey().equals("client"))continue;
            Object value = entry.getValue();
            if (value instanceof UnmodifiableConfig group) {
                var section = out.createSubConfig();
                writeSection(group, section);
                out.set(entry.getKey(), section);
            } else if (value instanceof ForgeConfigSpec.ConfigValue<?> setting && !entry.getKey().equals("debug")) {
                Object actual = setting.get();
                out.set(entry.getKey(), actual instanceof Enum<?> e ? e.name() : actual);
            }
        }
    }

    public record Snapshot(String toml) {
        public void encode(FriendlyByteBuf buffer) { buffer.writeUtf(toml, 262144); }
        public static Snapshot decode(FriendlyByteBuf buffer) { return new Snapshot(buffer.readUtf(262144)); }
        public static void handle(Snapshot message, Supplier<NetworkEvent.Context> supplied) {
            var context = supplied.get();
            if (!context.getNetworkManager().isMemoryConnection())
                context.enqueueWork(() -> ServerConfig.acceptServer(new TomlParser().parse(message.toml)));
            context.setPacketHandled(true);
        }
    }

    private BaseConfiguration() {}
}
