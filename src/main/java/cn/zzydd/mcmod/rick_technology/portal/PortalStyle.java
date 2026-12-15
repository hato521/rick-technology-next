package cn.zzydd.mcmod.rick_technology.portal;

import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import net.minecraft.util.Mth;

public enum PortalStyle {
    BLUE(0x59E8F7),
    GREEN(0x82F044),
    YELLOW(0xFFD75A);

    private final int color;

    PortalStyle(int color) {
        this.color = color;
    }

    public int color() {
        return color;
    }

    public static PortalStyle fromTier(PortalGunTier tier) {
        return switch (tier) {
            case PROTOTYPE -> BLUE;
            case RICK -> GREEN;
            case EVIL_MORTY -> YELLOW;
        };
    }

    public static PortalStyle byId(int id) {
        return values()[Mth.clamp(id, 0, values().length - 1)];
    }
}
