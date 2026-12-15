package cn.zzydd.mcmod.rick_technology.client.screen;

import cn.zzydd.mcmod.rick_technology.client.snapshot.SnapshotClient;
import cn.zzydd.mcmod.rick_technology.waypoint.PortalWaypoint;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;

import java.util.List;
import java.util.UUID;

/** Every preview is a passive draw over its owner. No widget can intercept a row click or a wheel release. */
public final class WaypointPreview {
    private static final int GAP = 4;
    private static final int PAD = 4;

    private WaypointPreview() {}

    static void row(GuiGraphics g, Font font, PortalWaypoint point, int anchor, int top,
                    List<FormattedCharSequence> hint) {
        ResourceLocation texture = SnapshotClient.texture(point.id(), 0);
        // Keep the side and near edge fixed while the pointer crosses the star, name and delete controls.
        // Reserve space for wrapped action hints even before those controls are hovered.
        int above = top - 2 * GAP, below = g.guiHeight() - top - 19 - 2 * GAP;
        int preferred = Mth.clamp(g.guiWidth() / 4, 160, 240);
        int hintHeight = hint.isEmpty() ? 0 : hint.size() * (font.lineHeight + 1) + PAD;
        int room = Math.max(above, below) - 2 * PAD - Math.max(hintHeight, 3 * (font.lineHeight + 1) + PAD);
        int w = Math.min(preferred, Math.max(56, room * 16 / 9));
        int h = texture == null ? 16 : height(w);
        int inner = w;
        for (var line : hint) inner = Math.max(inner, font.width(line));
        int full = h + hintHeight + 2 * PAD;
        int x = Mth.clamp(anchor - inner / 2, GAP + PAD, g.guiWidth() - inner - GAP - PAD);
        int y = (above >= below ? top - GAP - full : top + 19 + GAP) + PAD;
        g.pose().pushPose();
        try {
            g.pose().translate(0, 0, 350);
            frame(g,x,y,inner,h+hintHeight);
            int photoY = above >= below ? y+hintHeight : y;
            if (texture != null) photo(g,font,texture,x+(inner-w)/2,photoY,w,point.name());
            else g.drawCenteredString(font, missing(point.id(), 0), x+inner/2,photoY+4,0xffd1e2e8);
            int hintY = above >= below ? y : y+h+PAD;
            for (var line : hint) {
                g.drawString(font,line,x,hintY,0xffedf5fa,true);
                hintY+=font.lineHeight+1;
            }
        } finally {g.pose().popPose();}
    }

    /** The addon owns hover timing and all sector input. An empty slot keeps the existing HUD name. */
    public static void wheel(GuiGraphics g, Font font, PortalWaypoint point, int x, int y,
                             int radius, int screenW, int screenH) {
        ResourceLocation texture = SnapshotClient.texture(point.id(), 0);
        if (texture == null) return;
        int edge = GAP+PAD, right = screenW-edge;
        int w = Math.min(192, Math.min(screenW / 3, (screenH-2*edge)*16/9));
        int top = y-height(w)/2;
        if (right-w < x+radius+2*PAD) {
            // Narrow GUIs have unused space in the corners. Fit the nearest image corner outside the wheel.
            top = edge;
            while (w >= 48 && Math.hypot(Math.max(0,right-w-x),Math.max(0,y-top-height(w))) < radius+2*PAD) w-=2;
        }
        if (w < 48) return;
        frame(g,right-w,top,w,height(w));
        photo(g,font,texture,right-w,top,w,point.name());
    }

    static void enlarge(GuiGraphics g, Font font, ResourceLocation texture, int left, int top, int width) {
        // The detail thumbnails sit on the right. Expand to their left, never over the hover target.
        int w = Math.min(Math.min(left - 2*(PAD+GAP), (g.guiHeight()-2*(PAD+GAP))*16/9), 512);
        if (w <= width) return;
        int x = left-GAP-PAD-w;
        int y = Mth.clamp(top+(height(width)-height(w))/2, GAP+PAD,g.guiHeight()-GAP-PAD-height(w));
        g.pose().pushPose();
        try {
            g.pose().translate(0,0,350);
            frame(g,x,y,w,height(w));
            photo(g,font,texture,x,y,w,null);
        } finally {g.pose().popPose();}
    }

    static int height(int width) {return (width*9+8)/16;}

    private static void frame(GuiGraphics g,int x,int y,int w,int h) {
        int left=x-PAD,top=y-PAD,width=w+2*PAD,height=h+2*PAD;
        if(ConsoleAppearance.glass())
            GlassControls.surface(g,left,top,width,height,6,0xffb3d4dd,0xfa334b57,0xfa14242d);
        else {
            g.fill(left,top,left+width,top+height,PortalConsole.FRAME);
            g.renderOutline(left,top,width,height,PortalConsole.EDGE);
        }
    }

    static void photo(GuiGraphics g,Font font,ResourceLocation texture,int x,int y,int w,String name) {
        int h=height(w);
        g.blit(texture,x,y,w,h,0f,0f,512,288,512,288);
        if (name == null) return;
        if(font.width(name)>w-8)name=font.plainSubstrByWidth(name,Math.max(0,w-8-font.width("…")))+"…";
        int bottom=y+h;
        g.fillGradient(x,bottom-font.lineHeight-12,x+w,bottom,0x00111d24,0xd2071015);
        g.drawString(font,name,x+4,bottom-font.lineHeight-3,0xffffffff,true);
    }

    static Component missing(UUID id,int kind) {
        String state;
        if (SnapshotClient.loading(id,kind)) state="loading";
        else if (kind==0) state="later";
        else if (SnapshotClient.evicted(id)) state="evicted";
        else if (kind==2 && SnapshotClient.tracked(id) && !SnapshotClient.arrived(id))
            state=SnapshotClient.closed(id)?"unvisited":"awaiting";
        else state="missing";
        return Component.translatable("gui.rick_technology.snapshot."+state);
    }
}
