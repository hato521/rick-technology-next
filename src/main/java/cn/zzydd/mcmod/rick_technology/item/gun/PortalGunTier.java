package cn.zzydd.mcmod.rick_technology.item.gun;

import cn.zzydd.mcmod.rick_technology.config.ServerConfig;

public enum PortalGunTier {
    PROTOTYPE("blue_portal_gun", false),
    RICK("green_portal_gun", false),
    EVIL_MORTY("yellow_portal_gun", true);

    private final String itemId;
    private final boolean bypassesInterference;

    PortalGunTier(String itemId, boolean bypassesInterference) {
        this.itemId = itemId;
        this.bypassesInterference = bypassesInterference;
    }

    public String itemId() {
        return itemId;
    }

    // The public default* accessors read live values. GameplaySettings defines their defaults.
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
