package cn.zzydd.mcmod.rick_technology.client.screen;

import cn.zzydd.mcmod.rick_technology.Diagnostics;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;

import java.io.UncheckedIOException;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Six account-local recipes. Only the three active fields enter the gun's appearance packet. */
final class PaletteShelf {
    static final int COUNT = 6;
    static final int HEIGHT = 16;
    private static final int NAME_LIMIT = 64;
    private final String[] names = new String[COUNT];
    private final String[] colors = new String[COUNT];
    private final int x, y, span;
    private int editing = -1;
    private EditBox editor;

    PaletteShelf(PortalColorPicker picker) {
        x = picker.x;
        y = picker.slotsY();
        span = picker.columnWidth;
        for (int i = 0; i < COUNT; i++) {
            colors[i] = GearPreferences.read(key(i) + "colors", "");
            if (!valid(triple(i))) colors[i] = "";
            String name = GearPreferences.read(key(i) + "name", "");
            names[i] = name.isBlank() || name.length() > NAME_LIMIT ? defaultName(i) : name;
        }
    }

    private static String key(int slot) { return "palette." + slot + "."; }
    private static String defaultName(int slot) { return "配色" + (slot + 1); }
    boolean occupied(int slot) { return !colors[slot].isEmpty(); }
    int firstEmpty() {
        for (int i = 0; i < COUNT; i++) if (!occupied(i)) return i;
        return -1;
    }
    List<String> triple(int slot) { return Arrays.asList(colors[slot].split(",", -1)); }
    static boolean valid(List<String> values) {
        return values.size() == 3 && values.stream().allMatch(s -> s.equalsIgnoreCase("AUTO") || s.matches("#[a-fA-F0-9]{6}"));
    }
    void store(int slot, List<String> values) {
        if (occupied(slot)) throw new IllegalStateException("Palette slot is already occupied");
        if (!valid(values)) throw new IllegalArgumentException("Invalid palette");
        String encoded = String.join(",", values).toUpperCase(Locale.ROOT);
        GearPreferences.write(Map.of(key(slot) + "colors", encoded, key(slot) + "name", names[slot]));
        colors[slot] = encoded;
        Diagnostics.debug("GEAR_PALETTE_STORED slot={}", slot + 1);
    }

    private static final int CROSS = 10;
    int deleteAt(double mx, double my) {
        int slot = hit(mx, my);
        if (editing < 0 || slot < 0 || !occupied(slot)) return -1;
        return mx >= left(slot) + width(slot) - CROSS && my < top(slot) + CROSS ? slot : -1;
    }
    void delete(int slot) {
        GearPreferences.write(Map.of(key(slot) + "colors", "", key(slot) + "name", ""));
        colors[slot] = "";
        names[slot] = defaultName(slot);
        Diagnostics.debug("GEAR_PALETTE_DELETED slot={}", slot + 1);
    }
    int left(int slot) { return x + (slot % 3) * (span + 3) / 3; }
    int top(int slot) { return y + (slot / 3) * (HEIGHT + 3); }
    int width(int slot) { return x + (slot % 3 + 1) * (span + 3) / 3 - 3 - left(slot); }
    int hit(double mx, double my) {
        for (int i = 0; i < COUNT; i++)
            if (mx >= left(i) && mx < left(i) + width(i) && my >= top(i) && my < top(i) + HEIGHT) return i;
        return -1;
    }
    EditBox editor() { return editor; }
    int editing() { return editing; }
    EditBox rename(int slot) {
        editing = slot;
        if (!occupied(slot)) return null;
        editor = new EditBox(Minecraft.getInstance().font, left(slot), top(slot), width(slot) - CROSS, HEIGHT,
                Component.literal("配色名称"));
        editor.setMaxLength(NAME_LIMIT);
        editor.setValue(names[slot]);
        editor.setFocused(true);
        return editor;
    }
    void finishRename(boolean commit) throws UncheckedIOException {
        if (editor == null) { editing = -1; return; }
        if (commit) {
            String value = editor.getValue().strip();
            if (value.isEmpty()) value = defaultName(editing);
            if (!value.equals(names[editing])) {
                GearPreferences.write(Map.of(key(editing) + "name", value));
                names[editing] = value;
                Diagnostics.debug("GEAR_PALETTE_RENAMED slot={}", editing + 1);
            }
        }
        editor.setFocused(false);
        editor = null;
        editing = -1;
    }
    void draw(GuiGraphics g, int mx, int my, float dt) {
        var font = Minecraft.getInstance().font;
        for (int i = 0; i < COUNT; i++) {
            int l = left(i), t = top(i), w = width(i);
            g.fill(l, t, l + w, t + HEIGHT, PortalConsole.INSET);
            g.renderOutline(l, t, w, HEIGHT, PortalConsole.EDGE);
            if (!occupied(i)) continue;
            if (editing >= 0) {
                int crossX = l + w - CROSS;
                g.fill(crossX, t, l + w, t + CROSS, deleteAt(mx,my) == i ? 0xff8b3838 : PortalConsole.INSET);
                for (int n = 0; n < 6; n++) {
                    g.fill(crossX + 2 + n,t + 2 + n,crossX + 3 + n,t + 3 + n,0xffffaaaa);
                    g.fill(crossX + 7 - n,t + 2 + n,crossX + 8 - n,t + 3 + n,0xffffaaaa);
                }
                w -= CROSS;
            }
            if (i == editing) {
                editor.render(g, mx, my, dt);
                continue;
            }
            String label = names[i];
            int textWidth = font.width(label), available = w - 4;
            int textX = l + (w - textWidth) / 2;
            if (textWidth > available) {
                // Pause at each end so the first and last glyphs are readable.
                int overflow = textWidth - available;
                long travel = overflow * 48L;
                long phase = Util.getMillis() % (2 * (travel + 700));
                long offset = Math.min(phase - 700, 2 * travel + 700 - phase);
                textX = l + 2 - (int)(Math.max(0, Math.min(travel, offset)) / 48);
            }
            g.enableScissor(l + 2, t + 1, l + w - 2, t + HEIGHT - 1);
            g.drawString(font, label, textX, t + 4, PortalConsole.TEXT, false);
            g.disableScissor();
        }
    }
}
