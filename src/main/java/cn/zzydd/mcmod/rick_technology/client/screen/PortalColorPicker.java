package cn.zzydd.mcmod.rick_technology.client.screen;

import cn.zzydd.mcmod.rick_technology.config.GearSettings;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;

import java.awt.Color;
import java.util.Locale;

/** HSV is editor state only. The draft, preferences and network still use AUTO or #RRGGBB. */
final class PortalColorPicker {
    private enum Drag { NONE, SQUARE, HUE }
    private final PortalGunTier tier;
    final int x, y, size, columnWidth;
    private final int inputX;
    int layer;
    private float hue, saturation, value;
    private Drag drag = Drag.NONE;

    PortalColorPicker(PortalGunTier tier, int left, int top, int width, int height) {
        this.tier = tier;
        x = left + 10;
        y = top + 23;
        // Reserve enough space for all seven hex characters at the minimum console size.
        columnWidth = Math.min(width / 2 - 18, width - 152);
        inputX = Math.max(labelX() + LABEL_WIDTH + 3, left + width - 9 - 60);
        // Leave two rows below the hue strip even on the minimum console.
        size = Math.max(2, Math.min(height - 119, columnWidth));
    }

    int rowX() { return x + columnWidth + 12; }
    int slotsY() { return hueY() + 14; }
    static final int RANDOM_WIDTH = 23, LABEL_WIDTH = 38;
    int labelX() { return rowX() + RANDOM_WIDTH + 3; }
    int boxX() { return inputX; }
    private int hueY() { return y + size + 6; }
    boolean dragging() { return drag != Drag.NONE; }
    void release() { drag = Drag.NONE; }

    int swatch(int index, String text) {
        int rgb = GearSettings.rgb(text);
        if (rgb >= 0) return rgb;
        return originalSwatch(tier, index);
    }

    static int originalSwatch(PortalGunTier tier, int index) {
        // AUTO leaves the original paint untouched. These swatches represent its three pigments.
        return switch (tier) {
            case PROTOTYPE -> index == 0 ? 0x205abe : index == 1 ? 0x5ddcff : 0xdeffff;
            case RICK -> index == 0 ? 0x39a82d : index == 1 ? 0xc8ed52 : 0xf9ffd5;
            case EVIL_MORTY -> index == 0 ? 0xa97717 : index == 1 ? 0xffde3d : 0xffffff;
        };
    }

    void select(int index, String text) {
        layer = index;
        int rgb = swatch(index, text);
        float[] hsv = Color.RGBtoHSB(rgb >> 16, rgb >> 8 & 255, rgb & 255, null);
        // Gray has no hue and black has no saturation. Keep those controls usable at both edges.
        if (hsv[1] > 0) hue = hsv[0];
        if (hsv[2] > 0) saturation = hsv[1];
        value = hsv[2];
    }

    boolean press(double mx, double my) {
        if (mx < x || mx >= x + size) return false;
        if (my >= y && my < y + size) drag = Drag.SQUARE;
        else if (my >= hueY() && my < hueY() + 9) drag = Drag.HUE;
        else return false;
        return true;
    }

    String pick(double mx, double my) {
        float horizontal = (float) Mth.clamp((mx - x) / (size - 1), 0, 1);
        if (drag == Drag.HUE) hue = horizontal;
        else {
            saturation = horizontal;
            value = 1 - (float) Mth.clamp((my - y) / (size - 1), 0, 1);
        }
        return String.format(Locale.ROOT, "#%06X", Color.HSBtoRGB(hue, saturation, value) & 0xffffff);
    }

    void draw(GuiGraphics g) {
        int bar = hueY();
        g.renderOutline(x-1,y-1,size+2,size+2,PortalConsole.EDGE);
        g.renderOutline(x-1,bar-1,size+2,11,PortalConsole.EDGE);
        // Batch the vertical gradients so the drawn square and the input use the same HSV coordinates.
        g.drawManaged(() -> {
            for (int i = 0; i < size; ++i) {
                float t = (float)i / (size-1);
                g.fillGradient(x+i,y,x+i+1,y+size,Color.HSBtoRGB(hue,t,1),0xff000000);
                g.fill(x+i,bar,x+i+1,bar+9,Color.HSBtoRGB(t,1,1));
            }
        });
        int px = x + Math.round(saturation*(size-1));
        int py = y + Math.round((1-value)*(size-1));
        g.renderOutline(px-3,py-3,7,7,0xff171a1b);
        g.renderOutline(px-2,py-2,5,5,0xffffffff);
        int hx = x + Math.round(hue*(size-1));
        g.renderOutline(hx-2,bar-2,5,13,0xff171a1b);
        g.renderOutline(hx-1,bar-1,3,11,0xffffffff);
    }
}
