package cn.zzydd.mcmod.rick_technology.item.gun;

import cn.zzydd.mcmod.rick_technology.config.ServerConfig;

public enum PortalGunTier {
    PROTOTYPE("blue_portal_gun", 10_000, 1_000, 10, 2_000, false),
    RICK("green_portal_gun", 500_000, 500, 100, Integer.MAX_VALUE, false),
    EVIL_MORTY("yellow_portal_gun", 1_000_000, 1_500, 150, Integer.MAX_VALUE, true);

    private final String itemId;
    private final int defaultEnergyCapacity;
    private final int defaultOpenEnergyCost;
    private final int defaultFuelCapacity;
    private final int defaultMaxRange;
    private final boolean bypassesInterference;

    PortalGunTier(
            String itemId,
            int defaultEnergyCapacity,
            int defaultOpenEnergyCost,
            int defaultFuelCapacity,
            int defaultMaxRange,
            boolean bypassesInterference
    ) {
        this.itemId = itemId;
        this.defaultEnergyCapacity = defaultEnergyCapacity;
        this.defaultOpenEnergyCost = defaultOpenEnergyCost;
        this.defaultFuelCapacity = defaultFuelCapacity;
        this.defaultMaxRange = defaultMaxRange;
        this.bypassesInterference = bypassesInterference;
    }

    public String itemId() {
        return itemId;
    }

    // All gameplay numbers are server-configurable; the fields above only serve
    // as documentation of the default values used by ServerConfig.
    public int defaultEnergyCapacity() {
        return ServerConfig.gunInternalFE(this);
    }

    public int defaultOpenEnergyCost() {
        return ServerConfig.gunPerPortalFE(this);
    }

    public int defaultFuelCapacity() {
        return ServerConfig.gunInternalPortalFluid(this);
    }

    public boolean crossDimensional() {
        return ServerConfig.gunAllowCrossDimension(this);
    }

    public int defaultMaxRange() {
        return ServerConfig.gunMaxPortalDistance(this);
    }

    public boolean bypassesInterference() {
        return bypassesInterference;
    }
}
