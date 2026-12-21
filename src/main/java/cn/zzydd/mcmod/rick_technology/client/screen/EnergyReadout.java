package cn.zzydd.mcmod.rick_technology.client.screen;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/** 发电机和两档发射器共用电量条、占比及时间格式。余量如何换成秒由相应的设备决定。 */
record EnergyReadout(int x, int y, int width, int topColor, int bottomColor) {
    boolean contains(int mx, int my) {
        return mx >= x && mx < x + width && my >= y && my < y + 16;
    }

    void draw(GuiGraphics g, int left, int top, int value, int limit, boolean glass) {
        int sx = left + x, sy = top + y;
        int inner = width - 4;
        if (glass) GlassControls.surface(g, sx, sy, width, 16, 6, 0xad8daeb7, 0xe1102029, 0xc617323c);
        else g.fill(sx, sy, sx + width, sy + 16, 0xff10191e);
        if (value <= 0 || limit <= 0) return;
        int length = (int)Math.max(1, Math.min(inner, (long)value * inner / limit));
        // 极短的圆角条会只剩浅色描边，单独画实色以保留最后一格的仓位颜色。
        if (length <= 3) {
            g.fill(sx + 2, sy + 3, sx + 2 + length, sy + 13, topColor);
        } else if (glass) {
            GlassControls.surface(g, sx + 2, sy + 2, length, 12, 4, 0xa1ddfffe, topColor, bottomColor);
        } else {
            g.fillGradient(sx + 2, sy + 2, sx + 2 + length, sy + 14, topColor, bottomColor);
        }
    }

    static String percent(int value, int limit) {
        if (limit <= 0) return "–";
        long tenths = (long)value * 1000 / limit;
        if (tenths == 0 && value > 0) return "<0.1%";
        return tenths / 10 + (tenths % 10 == 0 ? "%" : "." + tenths % 10 + "%");
    }

    static Component duration(long seconds) {
        if (seconds >= 3600) return Component.translatable("gui.rick_technology.generator_hms", seconds / 3600, seconds / 60 % 60, seconds % 60);
        if (seconds >= 60) return Component.translatable("gui.rick_technology.generator_ms", seconds / 60, seconds % 60);
        return Component.translatable("gui.rick_technology.generator_s", seconds);
    }
}
