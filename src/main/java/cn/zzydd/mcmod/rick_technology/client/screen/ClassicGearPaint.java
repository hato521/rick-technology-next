package cn.zzydd.mcmod.rick_technology.client.screen;

import net.minecraft.client.gui.GuiGraphics;

/** The original gear surface shares the same fields, scissor rectangle and input handling as the glass view. */
final class ClassicGearPaint {
    static void trigger(GuiGraphics g, int x, int y, boolean hover) {
        g.fill(x,y,x+16,y+16,PortalConsole.INSET);
        g.renderOutline(x,y,16,16,hover?PortalConsole.GLOW:PortalConsole.EDGE);
    }
    static void popup(GuiGraphics g,int x,int y,int w,int h,int split) {
        g.fill(x,y,x+w,y+h,0xff1c2d35);
        g.renderOutline(x,y,w,h,PortalConsole.EDGE);
        g.fill(x+2,y+2,split-1,y+h-2,0xff14242b);
    }
    static void button(GuiGraphics g,int x,int y,int w,int h,boolean selected) {
        g.fill(x,y,x+w,y+h,PortalConsole.INSET);
        g.renderOutline(x,y,w,h,selected?PortalConsole.GLOW:PortalConsole.EDGE);
    }
    private ClassicGearPaint() {}
}
