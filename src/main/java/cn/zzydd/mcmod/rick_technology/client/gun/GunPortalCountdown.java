package cn.zzydd.mcmod.rick_technology.client.gun;

import cn.zzydd.mcmod.rick_technology.client.OwnedPortalSelection;
import cn.zzydd.mcmod.rick_technology.client.api.RickTechnologyClientApi.GunReadout;
import net.minecraft.client.Minecraft;

public final class GunPortalCountdown {
    private static java.lang.ref.WeakReference<net.minecraft.client.multiplayer.ClientLevel> world =
            new java.lang.ref.WeakReference<>(null);
    private static long deadline;
    private static int lastHundredths;
    private static GunReadout lastPage;

    public static void receive(long serverDeadline) {
        world = new java.lang.ref.WeakReference<>(Minecraft.getInstance().level);
        deadline = serverDeadline;
    }

    static GunReadout read(Minecraft mc) {
        if (deadline == 0 || mc.level == null || world.get() != mc.level) return null;
        return read(mc,deadline);
    }

    static GunReadout read(Minecraft mc,long end) {
        return read(mc, end, false);
    }

    static GunReadout aimed(Minecraft mc) {
        return read(mc, OwnedPortalSelection.aimedDeadline(mc.level), true);
    }

    static GunReadout read(Minecraft mc, long end, boolean full) {
        if (end == 0 || mc.level == null) return null;
        long ticks = end - mc.level.getGameTime();
        if (ticks <= 0 || !full && ticks > 100) return null;
        // Round up the final fraction: retaining a zero page after the deadline would mask the normal readout.
        int hundredths = (int)Math.ceil((ticks - mc.getFrameTime()) * 5.0);
        if (hundredths <= 0) return null;
        if (lastPage == null || lastHundredths != hundredths) {
            int fraction = hundredths % 100;
            String value = hundredths / 100 + "." + (fraction < 10 ? "0" : "") + fraction + " s";
            lastPage = GunReadout.value(value, "close");
            lastHundredths = hundredths;
        }
        return lastPage;
    }

    private GunPortalCountdown() {}
}
