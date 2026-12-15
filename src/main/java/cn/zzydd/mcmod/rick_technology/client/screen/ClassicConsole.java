package cn.zzydd.mcmod.rick_technology.client.screen;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/** Original console paint. Layout, input, navigation and server-backed state belong to the shared screen. */
final class ClassicConsole {
    static void backdrop(GuiGraphics g) {
        g.fillGradient(0,0,g.guiWidth(),g.guiHeight(),0x44090e10,0x60090e10);
    }

    static void frame(GuiGraphics g,Font font,PortalConsole f,Component title,int firstTool,int visibleTools) {
        g.fill(f.left,f.top,f.left+f.width,f.top+f.height,PortalConsole.FRAME);
        g.renderOutline(f.left,f.top,f.width,f.height,PortalConsole.EDGE);
        g.fill(f.left+2,f.top+24,f.left+f.width-2,f.top+25,PortalConsole.EDGE);
        g.fill(f.bodyX-2,f.top+28,f.left+f.width-3,f.top+f.height-3,PortalConsole.PANEL);
        g.drawString(font,font.plainSubstrByWidth(title.getString(),firstTool-f.left-12),f.left+7,f.top+9,PortalConsole.TEXT,false);
        for(int i=0;i<visibleTools;i++) {
            int x=firstTool+i*22;
            g.fill(x,f.top+2,x+20,f.top+22,PortalConsole.INSET);
            g.renderOutline(x,f.top+2,20,20,PortalConsole.EDGE);
        }
    }

    static void tab(GuiGraphics g,Font font,Button b,boolean selected) {
        int x=b.getX(),y=b.getY(),w=b.getWidth(),h=b.getHeight();
        g.fill(x,y,x+w,y+h,selected?0xff355945:b.isHoveredOrFocused()?0xff354951:PortalConsole.PANEL);
        g.renderOutline(x,y,w,h,selected?PortalConsole.GLOW:PortalConsole.EDGE);
        if(selected)g.fill(x+1,y+1,x+3,y+h-1,PortalConsole.GLOW);
        b.renderString(g,font,selected?PortalConsole.GLOW:b.active?PortalConsole.TEXT:PortalConsole.MUTED);
    }

    static void row(GuiGraphics g,int x,int y,int w,int h,boolean held) {
        g.fill(x,y,x+w,y+h,held?0xff36525b:0xff10191e);
        if(held)g.renderOutline(x,y,w,h,0xff8db7be);
    }

    static void miniButton(GuiGraphics g,Font font,int x,int y,int w,int h,Component text) {
        g.fill(x,y,x+w,y+h,0xff56636a);
        g.drawCenteredString(font,text,x+w/2,y+6,0xffffffff);
    }

    static void dialog(GuiGraphics g,int width,int height,int x,int y,int w,int h) {
        g.fill(0,0,width,height,0x88000000);
        g.fill(x,y,x+w,y+h,0xf0131b22);
        g.fill(x+3,y+3,x+w-3,y+h-3,0xff24343d);
    }
    static void reservoir(GuiGraphics g,PortalConsole f,int x,int y,int bottom) {
        g.fill(f.left+4,y-3,f.left+f.rail+1,f.top+f.height-3,PortalConsole.INSET);
        g.fill(x+2,y,x+21,bottom+1,0xff476266);
        g.fill(x,y+2,x+PortalDashboard.TUBE_WIDTH,bottom-1,0xff6d9294);
        g.fill(x+2,y+2,x+21,bottom-2,0xff102329);
    }
    static void battery(GuiGraphics g,int x,int y,int bottom) {
        g.fill(x,y,x+PortalDashboard.POWER_WIDTH,bottom,PortalConsole.EDGE);
        g.fill(x+2,y+2,x+15,bottom-2,PortalConsole.FRAME);
    }
    private ClassicConsole() {}
}
