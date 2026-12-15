package cn.zzydd.mcmod.rick_technology.block.entity;

import cn.zzydd.mcmod.rick_technology.config.ServerConfig;
import net.minecraft.util.Mth;

public enum EmitterTier {
    SUB_AETHER(2_000_000, 1_000, 8, 64, false),
    SUPER_AETHER(100_000_000, 5_000, 8, 128, true);

    private final int defaultCapacity;
    private final int defaultMaxRadius;
    private final int minRadius;
    private final int defaultRadius;
    private final boolean blocksAllPortalGuns;

    EmitterTier(int defaultCapacity, int defaultMaxRadius, int minRadius,
                int defaultRadius, boolean blocksAllPortalGuns) {
        this.defaultCapacity = defaultCapacity;
        this.defaultMaxRadius = defaultMaxRadius;
        this.minRadius = minRadius;
        this.defaultRadius = defaultRadius;
        this.blocksAllPortalGuns = blocksAllPortalGuns;
    }

    // Capacity and radius are server-configurable; the fields above only serve
    // as documentation of the default values used by ServerConfig.
    public int capacity() { return ServerConfig.emitterCapacity(this); }
    public int maxRadius() { return ServerConfig.maxEmitterRadius(this); }
    public int minRadius() { return minRadius; }
    public int defaultRadius() { return defaultRadius; }
    public boolean blocksAllPortalGuns() { return blocksAllPortalGuns; }

    /**
     * Energy cost per tick. The configured standard is the cost at radius 16:
     * <ul>
     *   <li>MULTIPLE: cost = standard * (radius / 16)</li>
     *   <li>EXPONENT: cost = standard * (radius / 16)^2</li>
     * </ul>
     */
    public int energyCost(int radius) {
        double standard = ServerConfig.emitterStandardPerTickFE(this);
        double factor = switch (ServerConfig.emitterCalculationMode(this)) {
            case MULTIPLE -> radius / 16.0;
            case EXPONENT -> (radius / 16.0) * (radius / 16.0);
        };
        double cost = standard * factor;
        if (!Double.isFinite(cost) || cost >= Integer.MAX_VALUE) return Integer.MAX_VALUE;
        return Math.max(1, (int)Math.round(cost));
    }

    public static EmitterTier byId(int id) {
        return values()[Mth.clamp(id, 0, values().length - 1)];
    }
}
