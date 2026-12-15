package cn.zzydd.mcmod.rick_technology.client.screen;

import cn.zzydd.mcmod.rick_technology.Diagnostics;

import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** Per-client display preferences. Menus, slot ownership and game packets are independent of the selected skin. */
public final class ConsoleAppearance {
    public static final String STYLE_KEY = "consoleGlass";
    private static final String STRONG_KEY = "consoleGlassStrong";
    private static boolean glass = true;
    private static boolean strong = true;

    public static boolean glass() { return glass; }
    public static boolean strong() { return strong; }

    static void refresh() {
        glass = !"0".equals(GearPreferences.read(STYLE_KEY, "1"));
        strong = !"0".equals(GearPreferences.read(STRONG_KEY, "1"));
    }

    public static void addSetting(GearOverlay.Page local) {
        local.choice(STYLE_KEY, "液态玻璃", List.of("使用经典控制面板。", "使用带背景折射的玻璃控制面板。"),
                glass ? 1 : 0, 1, "关闭", "开启");
        local.choice(STRONG_KEY, "折射强度", List.of("玻璃边缘轻微弯折背景。", "玻璃边缘的折射更明显。"),
                strong ? 1 : 0, 1, "轻", "强");
    }

    public static boolean isSetting(String key) {
        return STYLE_KEY.equals(key) || STRONG_KEY.equals(key);
    }

    /** A purely visual save from either gear form needs no server acknowledgment. */
    public static boolean localOnly(Map<String,String> changes, Consumer<String> reply) {
        if (changes.isEmpty() || !changes.keySet().stream().allMatch(ConsoleAppearance::isSetting)) return false;
        try {
            GearPreferences.write(changes);
        } catch (UncheckedIOException ex) {
            Diagnostics.error("Cannot save console appearance", ex);
            reply.accept("本机设置保存失败");
            return true;
        }
        Diagnostics.debug("CONSOLE_APPEARANCE glass={} strong={}", glass, strong);
        reply.accept("");
        return true;
    }

    private ConsoleAppearance() {}
}
