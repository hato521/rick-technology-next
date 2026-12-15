package cn.zzydd.mcmod.rick_technology.config;

import cn.zzydd.mcmod.rick_technology.network.FacePalette;
import cn.zzydd.mcmod.rick_technology.Diagnostics;
import net.minecraftforge.common.ForgeConfigSpec;

public final class PortalVisualConfig {
    public enum Mode { FULL, SOFT, OFF }
    public enum CloseMode { VIEW, OLDEST, NEWEST, ALL }
    public enum CloseGesture { TAP, HOLD }
    public enum OutlineMode { OFF, CURRENT, ALL }
    public static final String CLOSE_MODE_KEY = "portalCloseMode", OUTLINE_MODE_KEY = "portalOutline";
    public static final String CLOSE_GESTURE_KEY = "portalCloseGesture";
    public static final String CLOSE_MODE_HELP = "视野内是否有人受场视角限制。按视角关门时，候选门受当前视场角（FOV）和屏幕边界限制。视野内只有自己的一对门就关这一对；有多对时关闭门面离准星最近的一对。隔墙也可选，远近不决定优先级。视野内没有自己的门时，关闭自己最后开启的一对，可跨维度。";
    public static final String OUTLINE_HELP = "隔墙透视你开出的传送门";
    static final ForgeConfigSpec SPEC;
    static final ForgeConfigSpec.EnumValue<Mode> TRANSIT;
    private static final ForgeConfigSpec.EnumValue<CloseMode> CLOSE_MODE;
    private static final ForgeConfigSpec.EnumValue<CloseGesture> CLOSE_GESTURE;
    private static final ForgeConfigSpec.EnumValue<OutlineMode> OUTLINE_MODE;
    private static final ForgeConfigSpec.ConfigValue<String> BASE, SURFACE, HIGHLIGHT;
    private static final ForgeConfigSpec.BooleanValue SOUND_PHYSICS;
    private static volatile FacePalette palette = FacePalette.AUTO;
    private static volatile Mode transit = Mode.FULL;
    private record Controls(CloseMode closeMode, CloseGesture closeGesture, OutlineMode outlineMode) {}
    private static volatile Controls controls = new Controls(CloseMode.VIEW, CloseGesture.TAP, OutlineMode.OFF);
    static {
        var builder = new ForgeConfigSpec.Builder();
        TRANSIT = builder.comment("本机穿门特效：FULL / SOFT / OFF").defineEnum("portalTransitEffects", Mode.FULL);
        CLOSE_MODE = builder.comment("关门模式：VIEW 视角选门 / OLDEST 先开先关 / NEWEST 后开先关 / ALL 一键全关。",
                CLOSE_MODE_HELP).defineEnum(CLOSE_MODE_KEY, CloseMode.VIEW);
        CLOSE_GESTURE = builder.comment("关门按键：TAP 点按 / HOLD 长按。")
                .defineEnum(CLOSE_GESTURE_KEY, CloseGesture.TAP);
        OUTLINE_MODE = builder.comment(OUTLINE_HELP, "OFF 关闭 / CURRENT 透视当前门 / ALL 透视全部门。")
                .defineEnum(OUTLINE_MODE_KEY, OutlineMode.OFF);
        builder.comment("本人新开绿门的配色，所有观察者可见。AUTO 使用原色，或填写 #RRGGBB。").push("portalFace");
        BASE = color(builder, "baseColor");
        SURFACE = color(builder, "surfaceColor");
        HIGHLIGHT = color(builder, "highlightColor");
        builder.pop();
        SOUND_PHYSICS = builder.comment("Sound Physics Remastered 1.20.1-1.5.1 传送门声学兼容。本机重启后生效。")
                .define(SoundPhysicsCompatibility.KEY, false);
        SPEC = builder.build();
    }
    private static ForgeConfigSpec.ConfigValue<String> color(ForgeConfigSpec.Builder builder, String key) {
        return builder.define(key, "AUTO", value -> value instanceof String s && (s.equals("AUTO") || s.matches("#[0-9a-fA-F]{6}")));
    }
    private static int rgb(String s) { return s.equals("AUTO") ? -1 : Integer.parseInt(s.substring(1),16); }
    static void refresh() {
        palette = new FacePalette(rgb(BASE.get()), rgb(SURFACE.get()), rgb(HIGHLIGHT.get()));
        transit = TRANSIT.get();
        controls = new Controls(CLOSE_MODE.get(), CLOSE_GESTURE.get(), OUTLINE_MODE.get());
    }
    public static void saveControls(CloseMode close, OutlineMode outline) {
        saveControls(close, null, outline);
    }
    public static void saveControls(CloseMode close, CloseGesture gesture, OutlineMode outline) {
        if (close == null && gesture == null && outline == null) return;
        if (close != null) CLOSE_MODE.set(close);
        if (gesture != null) CLOSE_GESTURE.set(gesture);
        if (outline != null) OUTLINE_MODE.set(outline);
        SPEC.save();
        refresh();
        Diagnostics.debug("PORTAL_CONTROLS_UPDATED closeMode={} closeGesture={} outlineMode={}", closeMode(), closeGesture(), outlineMode());
    }
    public static FacePalette palette() { return palette; }
    public static boolean soundPhysicsRequested() { return SOUND_PHYSICS.get(); }
    public static void saveSoundPhysics(boolean enabled) {
        SOUND_PHYSICS.set(enabled);
        SPEC.save();
        Diagnostics.debug("PORTAL_SOUND_COMPAT_SAVED enabled={} apply=next_client_start", enabled);
    }
    public static Mode mode() { return transit; }
    public static CloseMode closeMode() { return controls.closeMode(); }
    public static CloseGesture closeGesture() { return controls.closeGesture(); }
    public static OutlineMode outlineMode() { return controls.outlineMode(); }
    private PortalVisualConfig() {}
}
