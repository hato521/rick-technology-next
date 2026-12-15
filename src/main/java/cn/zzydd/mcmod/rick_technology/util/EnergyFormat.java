package cn.zzydd.mcmod.rick_technology.util;

import java.util.Locale;

public final class EnergyFormat {
    public static String compact(long value) {
        long absolute = Math.abs(value);
        if (absolute >= 1_000_000_000L) return decimal(value / 1_000_000_000.0, "G");
        if (absolute >= 1_000_000L) return decimal(value / 1_000_000.0, "M");
        if (absolute >= 1_000L) return decimal(value / 1_000.0, "K");
        return Long.toString(value);
    }

    private static String decimal(double value, String suffix) {
        return String.format(Locale.ROOT, "%.2f %s", value, suffix);
    }

    private EnergyFormat() {
    }
}
