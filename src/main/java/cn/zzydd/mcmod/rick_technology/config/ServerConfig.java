package cn.zzydd.mcmod.rick_technology.config;

import cn.zzydd.mcmod.rick_technology.block.entity.EmitterTier;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import cn.zzydd.mcmod.rick_technology.portal.PortalStyle;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.ForgeConfigSpec;

import java.util.List;

/**
 * Server-authoritative configuration. All gameplay numbers live here so server
 * admins can tune them without touching code. Defaults match the values that
 * were previously hard-coded (see docs/CONFIG_SYSTEM_DESIGN.md).
 */
public final class ServerConfig {
    private static final GameplaySettings LOCAL = new GameplaySettings();
    private static volatile GameplaySettings current = LOCAL;
    public static final ForgeConfigSpec SPEC = LOCAL.spec;

    public static boolean localDebug() { return LOCAL.debug.get(); }

    static void acceptServer(com.electronwill.nightconfig.core.CommentedConfig snapshot) {
        GameplaySettings remote = new GameplaySettings();
        remote.spec.correct(snapshot);
        remote.spec.setConfig(snapshot);
        current = remote;
    }

    public static void disconnected() { current = LOCAL; }

    // [portal]
    public static int maxPortalOpenTicks() {
        return current.MAX_PORTAL_OPEN_SECONDS.get() * 20;
    }

    public static int portalOpenTicks() {
        return current.PORTAL_OPEN_TICKS.get();
    }

    public static int portalCloseTicks() {
        return current.PORTAL_CLOSE_TICKS.get();
    }

    public static int portalPairLimit(PortalStyle style) {
        return portalPairLimits().forStyle(style);
    }

    public static PortalPairLimits portalPairLimits() {
        GameplaySettings settings = current;
        return new PortalPairLimits(
                normalizePortalPairLimit(settings.BLUE_OPEN_PORTAL_PAIRS.get().doubleValue()),
                normalizePortalPairLimit(settings.GREEN_OPEN_PORTAL_PAIRS.get().doubleValue()),
                normalizePortalPairLimit(settings.GOLD_OPEN_PORTAL_PAIRS.get().doubleValue()));
    }

    public static int parsePortalPairLimit(String raw) {
        try {
            return normalizePortalPairLimit(Double.parseDouble(raw));
        } catch (NumberFormatException invalid) {
            return 1;
        }
    }

    private static int normalizePortalPairLimit(double value) {
        return Double.isFinite(value) ? Math.max(1, Math.min(100, (int) value)) : 1;
    }

    public record PortalPairLimits(int blue, int green, int yellow) {
        public int forStyle(PortalStyle style) {
            return switch (style) {
                case BLUE -> blue;
                case GREEN -> green;
                case YELLOW -> yellow;
            };
        }
    }

    // [portalGun]
    public static PortalClosingDamageMode portalClosingDamageMode() {
        return current.PORTAL_CLOSING_DAMAGE_MODE.get();
    }

    public static void setClosingDamage(PortalClosingDamageMode mode, net.minecraft.server.MinecraftServer server) {
        if (LOCAL.PORTAL_CLOSING_DAMAGE_MODE.get() == mode) return;
        LOCAL.PORTAL_CLOSING_DAMAGE_MODE.set(mode);
        LOCAL.spec.save();
        BaseConfiguration.broadcast(server);
    }

    public static int portalOpenDistance() {
        return current.PORTAL_OPEN_DISTANCE.get();
    }

    public static int maxPortalOpenDistance() {
        return current.MAX_PORTAL_OPEN_DISTANCE.get();
    }

    public static int maxWaypointsPerPlayer() {
        return current.MAX_WAYPOINTS_PER_PLAYER.get();
    }

    public static int maxPortalHistoryPerPlayer() {
        return current.MAX_PORTAL_HISTORY_PER_PLAYER.get();
    }

    public static long historySnapshotBudget() {
        return LOCAL.HISTORY_SNAPSHOT_MIB.get().longValue() << 20;
    }

    public static boolean allowsPortalDimensions(PortalGunTier tier, ResourceKey<Level> source, ResourceKey<Level> target) {
        return allowsDimensionPair(source, target) && (gunAllowCrossDimension(tier) || source.equals(target));
    }

    public static boolean allowsDimensionPair(ResourceKey<Level> source, ResourceKey<Level> target) {
        List<? extends String> blacklist = current.PORTAL_DIMENSION_BLACKLIST.get();
        return !blacklist.contains(source.location().toString()) && !blacklist.contains(target.location().toString());
    }

    // [portalGun.blue]
    public static boolean prototypeOverloadBreaksBlocks() {
        return current.BLUE_OVERLOAD_BREAKS_BLOCKS.get();
    }

    // [portalGun.gold]
    public static boolean evilMortyBypassesWorldBorder() {
        return current.GOLD_ALLOW_BYPASSES_WORLD_BORDER.get();
    }

    // [portalGun.blue/green/gold]
    public static int gunInternalFE(PortalGunTier tier) {
        return switch (tier) {
            case PROTOTYPE -> current.BLUE_INTERNAL_FE.get();
            case RICK -> current.GREEN_INTERNAL_FE.get();
            case EVIL_MORTY -> current.GOLD_INTERNAL_FE.get();
        };
    }

    public static int fluidTransferUses() { return current.FLUID_TRANSFER_USES.get(); }

    public static int gunInternalPortalFluid(PortalGunTier tier) {
        return switch (tier) {
            case PROTOTYPE -> current.BLUE_INTERNAL_PORTAL_FLUID.get();
            case RICK -> current.GREEN_INTERNAL_PORTAL_FLUID.get();
            case EVIL_MORTY -> current.GOLD_INTERNAL_PORTAL_FLUID.get();
        };
    }

    public static int gunPerPortalFE(PortalGunTier tier) {
        return switch (tier) {
            case PROTOTYPE -> current.BLUE_PER_PORTAL_FE.get();
            case RICK -> current.GREEN_PER_PORTAL_FE.get();
            case EVIL_MORTY -> current.GOLD_PER_PORTAL_FE.get();
        };
    }

    public static int gunMaxPortalDistance(PortalGunTier tier) {
        return switch (tier) {
            case PROTOTYPE -> current.BLUE_MAX_PORTAL_DISTANCE.get();
            case RICK -> current.GREEN_MAX_PORTAL_DISTANCE.get();
            case EVIL_MORTY -> current.GOLD_MAX_PORTAL_DISTANCE.get();
        };
    }

    public static int gunMaxRandomPortalDistance(PortalGunTier tier) {
        return switch (tier) {
            case PROTOTYPE -> current.BLUE_MAX_RANDOM_PORTAL_DISTANCE.get();
            case RICK -> current.GREEN_MAX_RANDOM_PORTAL_DISTANCE.get();
            case EVIL_MORTY -> current.GOLD_MAX_RANDOM_PORTAL_DISTANCE.get();
        };
    }

    public static int randomTargetRange(PortalGunTier tier) {
        int configured=gunMaxRandomPortalDistance(tier);
        if(tier!=PortalGunTier.PROTOTYPE)return configured;
        int safeRange=gunMaxPortalDistance(tier);
        return configured==0?safeRange:Math.min(configured,safeRange);
    }

    public static boolean gunAllowCrossDimension(PortalGunTier tier) {
        return switch (tier) {
            case PROTOTYPE -> false;
            case RICK -> current.GREEN_ALLOW_CROSS_DIMENSION.get();
            case EVIL_MORTY -> current.GOLD_ALLOW_CROSS_DIMENSION.get();
        };
    }

    // [portalGun.gold.btc]
    public static boolean btcAllowCrossSaves() {
        return current.BTC_ALLOW_CROSS_SAVES.get();
    }

    public static int btcEmergencyReturnDamage() {
        return current.BTC_EMERGENCY_RETURN_DAMAGE.get();
    }

    public static double btcEmergencyReturnExtraFE() {
        return current.BTC_EMERGENCY_RETURN_EXTRA_FE.get();
    }

    public static double btcEmergencyReturnExtraPortalFluid() {
        return current.BTC_EMERGENCY_RETURN_EXTRA_PORTAL_FLUID.get();
    }

    public static int btcEmergencyReturnCooldownTicks() {
        return current.BTC_EMERGENCY_RETURN_COOLDOWN.get() * 20;
    }

    // [emitter.Sub-Aether / Super-Aether]
    public static int emitterCapacity(EmitterTier tier) {
        return tier == EmitterTier.SUPER_AETHER
                ? current.SUPER_AETHER_EMITTER_INTERNAL_FE.get()
                : current.SUB_AETHER_EMITTER_INTERNAL_FE.get();
    }

    public static int maxEmitterRadius(EmitterTier tier) {
        return tier == EmitterTier.SUPER_AETHER
                ? current.SUPER_AETHER_EMITTER_MAX_RADIUS.get()
                : current.SUB_AETHER_EMITTER_MAX_RADIUS.get();
    }

    public static int emitterStandardPerTickFE(EmitterTier tier) {
        return tier == EmitterTier.SUPER_AETHER
                ? current.SUPER_AETHER_EMITTER_STANDARD_FE.get()
                : current.SUB_AETHER_EMITTER_STANDARD_FE.get();
    }

    public static EmitterCalculationMode emitterCalculationMode(EmitterTier tier) {
        return tier == EmitterTier.SUPER_AETHER
                ? current.SUPER_AETHER_EMITTER_MODE.get()
                : current.SUB_AETHER_EMITTER_MODE.get();
    }

    // [generator.aether_crystal]
    public static int generatorCapacity() {
        return current.GENERATOR_INTERNAL_FE.get();
    }

    public static int generatorAetherCrystalMinutes() {
        return current.GENERATOR_AETHER_CRYSTAL_MINUTES.get();
    }

    public static int generatorSubAetherCrystalMinutes() {
        return current.GENERATOR_SUB_AETHER_CRYSTAL_MINUTES.get();
    }

    public static int generatorSuperAetherCrystalMinutes() {
        return current.GENERATOR_SUPER_AETHER_CRYSTAL_MINUTES.get();
    }

    public static int generatorGenerateRate() {
        return current.GENERATOR_GENERATE_RATE.get();
    }

    public static int generatorOutputRate() {
        return current.GENERATOR_OUTPUT_RATE.get();
    }

    private ServerConfig() {
    }
}
