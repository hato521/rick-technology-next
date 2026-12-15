package cn.zzydd.mcmod.rick_technology.client.api;

import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;

/** Shared row-index scrollbar. The screen supplies only the rows and owns its data window. */
public final class PanelScroll {
    private int right, top, height, total, visible, offset, grip;
    private boolean dragging;
    private int edge;
    private long edgeTime;

    public void layout(int right, int top, int height, int totalRows, int visibleRows) {
        this.right = right;
        this.top = top;
        this.height = Math.max(0, height);
        total = Math.max(0, totalRows);
        visible = Math.max(1, visibleRows);
        offset = Mth.clamp(offset, 0, maximum());
        if (maximum() == 0) { dragging = false; edge = 0; }
    }

    private int maximum() { return Math.max(0, total - visible); }
    private int thumb() { return Math.min(height, Math.max(8, Math.round((float)height * visible / Math.max(1,total)))); }
    private int thumbTop() { return top + Math.round((float) (height - thumb()) * offset / Math.max(1, maximum())); }
    public int offset() { return offset; }
    public void offset(int row) { offset = Mth.clamp(row, 0, maximum()); edge = 0; }
    public boolean dragging() { return dragging; }
    public boolean wheel(double delta) {
        if (delta == 0 || maximum() == 0) return false;
        int direction = delta > 0 ? -1 : 1;
        int next = Mth.clamp(offset + direction, 0, maximum());
        if (next == offset) recoil(-direction);
        else { offset = next; edge = 0; }
        return true;
    }

    private void recoil(int direction) {
        edge = direction;
        edgeTime = Util.getMillis();
    }
    public int bounce() {
        double progress = Mth.clamp((Util.getMillis() - edgeTime) / 150.0, 0, 1);
        return (int)Math.round(4 * edge * (1 - progress) * (1 - progress));
    }
    public boolean press(double x, double y) {
        if (maximum() == 0 || x < right - 7 || x >= right || y < top || y >= top + height) return false;
        grip = y >= thumbTop() && y < thumbTop() + thumb() ? (int)y - thumbTop() : thumb() / 2;
        dragging = true;
        return drag(x,y);
    }
    public boolean drag(double x, double y) {
        if (!dragging) return false;
        double position = (y - top - grip) / Math.max(1, height - thumb());
        offset((int)Math.round(Mth.clamp(position, 0, 1) * maximum()));
        if (y < top) recoil(1);
        else if (y >= top + height) recoil(-1);
        return true;
    }
    public boolean release() { boolean held = dragging; dragging = false; return held; }
    public void draw(GuiGraphics graphics) {
        if (maximum() == 0 || height == 0) return;
        graphics.fill(right - 5, top, right - 1, top + height, 0xff102027);
        int y = thumbTop();
        graphics.fill(right - 5, y, right - 1, y + thumb(), dragging ? 0xff82f1a2 : 0xff99b2b8);
    }
}
