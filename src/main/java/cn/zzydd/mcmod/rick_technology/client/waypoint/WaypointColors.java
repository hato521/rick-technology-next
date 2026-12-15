package cn.zzydd.mcmod.rick_technology.client.waypoint;

import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import net.minecraft.util.Mth;

public final class WaypointColors {
    private static final int[] COLORS = {
            0xFF000000, 0xFF0000AA, 0xFF00AA00, 0xFF00AAAA,
            0xFFAA0000, 0xFFAA00AA, 0xFFFFAA00, 0xFFAAAAAA,
            0xFF555555, 0xFF5555FF, 0xFF55FF55, 0xFF55FFFF,
            0xFFFF5555, 0xFFFF55FF, 0xFFFFFF55, 0xFFFFFFFF
    };

    public static int argb(int index) { return COLORS[Mth.clamp(index, 0, COLORS.length - 1)]; }

    /** The swatch keeps its saved dye. Dark dyes use light ink for names on the dark list. */
    public static int labelColor(int index) {
        int color = argb(index);
        int red = (color >>> 16) & 255, green = (color >>> 8) & 255, blue = color & 255;
        return 2126 * red + 7152 * green + 722 * blue < 1100000 ? 0xFFDFE9EC : color;
    }

    public static int defaultFor(PortalGunTier tier) {
        return switch (tier) {
            case PROTOTYPE -> 11;
            case RICK -> 10;
            case EVIL_MORTY -> 14;
        };
    }

    private WaypointColors() {
    }
}
