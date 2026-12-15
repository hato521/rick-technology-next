package cn.zzydd.mcmod.rick_technology.client.screen;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.Slot;
import org.joml.Matrix4f;

import java.util.List;

/** Lightweight tinted surfaces for the dense controls above the shared optical glass. */
public final class GlassControls {
    private static final int STEPS = 4;
    private static final int VERTICES = 4 * (STEPS + 1);
    private static final float[] DX = new float[VERTICES];
    private static final float[] DY = new float[VERTICES];
    static {
        for (int i = 0; i < VERTICES; i++) {
            double angle = (i / (STEPS + 1) + i % (STEPS + 1) / (double) STEPS) * Math.PI / 2;
            DX[i] = (float) Math.cos(angle);
            DY[i] = (float) Math.sin(angle);
        }
    }

    public static Action button(int x, int y, int width, int height, Component label, Button.OnPress onPress) {
        return new Action(x, y, width, height, label, onPress);
    }

    public static final class Action extends Button {
        private int accent;
        private boolean selected;
        private final Hover hover=new Hover();

        Action(int x, int y, int width, int height, Component label, OnPress onPress) {
            super(x, y, width, height, label, onPress, DEFAULT_NARRATION);
        }

        public void accent(int color, boolean selected) {
            this.accent = color;
            this.selected = selected;
        }

        @Override public void onPress() {
            if(ConsoleAppearance.glass())hover.pressedAt = Util.getMillis();
            super.onPress();
        }

        @Override protected void renderWidget(GuiGraphics g, int mx, int my, float partial) {
            if(!ConsoleAppearance.glass()){super.renderWidget(g,mx,my,partial);return;}
            boolean hot=isHovered() || isFocused() && Minecraft.getInstance().getLastInputType().isKeyboard();
            int tint=accent!=0?accent:PortalConsole.activeAccent();
            float amount = hover.amount(hot,active);
            if (active) {
                // These are individual buttons. Dense list cells still use the batched surface below.
                GlassMaterial.panel(g,getX(),getY(),getWidth(),getHeight(),radius(getHeight()),tint,amount*.74f);
            } else chrome(g,getX(),getY(),getWidth(),getHeight(),0,false,tint);
            if(selected && active) g.fill(getX()+7,getY()+getHeight()-3,getX()+getWidth()-7,getY()+getHeight()-2,tint);
            Font font = Minecraft.getInstance().font;
            int text = active ? 0xfff2f9fa : 0xffaab9bd;
            if (font.width(getMessage()) > getWidth() - 6) renderScrollingString(g, font, 3, text);
            else g.drawString(font, getMessage(), getX() + (getWidth() - font.width(getMessage())) / 2,
                    getY() + (getHeight() - font.lineHeight + 1) / 2, text, true);
        }
    }

    /** A widget or a visible row slot owns its hover, even when the screen scrolls underneath it. */
    public static final class Hover {
        private long lastFrame, pressedAt;
        private float value;
        public void draw(GuiGraphics g,int x,int y,int w,int h,boolean hovered,boolean active,int accent) {
            if(!ConsoleAppearance.glass()){g.fill(x,y,x+w,y+h,active?0xff56636a:0xff303a3f);return;}
            chrome(g,x,y,w,h,amount(hovered,active),active,accent);
        }
        private float amount(boolean hovered, boolean active) {
            long now=Util.getMillis();
            float target=active && hovered?1:0;
            float blend=1-(float)Math.exp(-Math.min(200,Math.max(0,now-lastFrame))/45.0);
            value=Mth.lerp(lastFrame==0?0:blend,value,target);
            lastFrame=now;
            float press=Mth.clamp(1-(now-pressedAt)/130f,0,1);
            return active?Math.min(1,value+press*.20f):0;
        }
    }

    static Hover[] hoverSlots(int count) {
        var slots=new Hover[count];
        java.util.Arrays.setAll(slots,i->new Hover());
        return slots;
    }

    public static void chrome(GuiGraphics g,int x,int y,int w,int h,boolean hovered,boolean active) {
        chrome(g,x,y,w,h,hovered && active?1f:0f,active,PortalConsole.activeAccent());
    }

    private static void chrome(GuiGraphics g,int x,int y,int w,int h,float hover,boolean active,int accent) {
        surface(g,x,y,w,h,radius(h),active?0x948ea8ae:0x60829498,
                active?0xaa50646c:0x79405359,active?0xa32c3944:0x722d373d);
        if(hover>.003f) GlassMaterial.panelOpacity(g,x,y,w,h,radius(h),accent,.68f,hover);
    }

    public static EditBox field(Font font, int x, int y, int width, int height, Component label) {
        return new EditBox(font, x, y, width, height, label) {
            // Vanilla keeps its full bounds and four-pixel text/click inset in both themes.
            @Override public int getInnerWidth() { return Math.max(0, getWidth() - 8); }

            @Override public void renderWidget(GuiGraphics g, int mx, int my, float partial) {
                if(!ConsoleAppearance.glass()){super.renderWidget(g,mx,my,partial);return;}
                surface(g, getX(), getY(), getWidth(), getHeight(), radius(getHeight()),
                        isFocused() ? 0xffc9f6ff : (isHovered() ? 0xd7e2f6ff : 0x7cb6d2e3),
                        0xa00b1524, 0x70445463);
                g.pose().pushPose();
                g.pose().translate(4, (getHeight() - 8) / 2, 0);
                setBordered(false);
                setTextColor(0xffeff8f8);
                try { super.renderWidget(g, mx, my, partial); }
                finally { setBordered(true); setTextColor(0xffe0e0e0);g.pose().popPose(); }
            }
        };
    }

    private static int radius(int h) { return Math.min(10, Math.max(2, h / 2)); }

    /** Standalone extension pages (BTC) keep their own layout and classic background. */
    public static boolean standalone(GuiGraphics g, int x, int y, int width, int height, int accent) {
        if (!ConsoleAppearance.glass()) return false;
        PortalConsole.backdrop(g);
        GlassMaterial.body(g, x, y, width, height, 13, accent);
        return true;
    }

    /** The addon and BTC draw one batch of sockets behind the actual menu slots, without moving items or hit areas. */
    public static void sockets(GuiGraphics g, int left, int top, List<? extends Slot> slots, int highlighted) {
        var type = RenderType.gui();
        var out = g.bufferSource().getBuffer(type);
        var pose = g.pose().last().pose();
        for (int i = 0; i < slots.size(); i++) {
            Slot slot = slots.get(i);
            if (slot.isActive()) appendSurface(out, pose, left + slot.x - 1, top + slot.y - 1, 18, 18, 3,
                    i < highlighted ? 0xcd9bbbc0 : 0x888ba2aa, 0xba18303a, 0xdd18242e);
        }
        g.bufferSource().endBatch(type);
    }

    // The thin rim and inner gradient share one GUI batch. No scene capture is needed for a list of buttons.
    public static void surface(GuiGraphics g, float x, float y, float w, float h, float radius, int rim, int top, int bottom) {
        if (w <= 0 || h <= 0) return;
        var type = RenderType.gui();
        appendSurface(g.bufferSource().getBuffer(type), g.pose().last().pose(), x, y, w, h, radius, rim, top, bottom);
        g.bufferSource().endBatch(type);
    }

    private static void appendSurface(VertexConsumer out, Matrix4f pose, float x, float y, float w, float h,
                                      float radius, int rim, int top, int bottom) {
        radius = Math.min(radius, Math.min(w, h) * .5f);
        float inner = Math.max(0, radius - .75f);
        float centerX = x + w / 2, centerY = y + h / 2;
        int middle = mix(top, bottom, .5f);
        int lowerRim = (rim & 0xffffff) | ((int)((rim >>> 24) * .38f) << 24);
        for (int i = 0; i < VERTICES; i++) {
            int next = (i + 1) % VERTICES;
            int a = i / (STEPS + 1), b = next / (STEPS + 1);
            float ax = a == 0 || a == 3 ? x + w - radius : x + radius;
            float ay = a < 2 ? y + h - radius : y + radius;
            float bx = b == 0 || b == 3 ? x + w - radius : x + radius;
            float by = b < 2 ? y + h - radius : y + radius;
            float outerAY = ay + radius * DY[i], outerBY = by + radius * DY[next];
            float innerAX = ax + inner * DX[i], innerBX = bx + inner * DX[next];
            float innerAY = ay + inner * DY[i], innerBY = by + inner * DY[next];
            int rimA = mix(rim, lowerRim, (outerAY - y) / h), rimB = mix(rim, lowerRim, (outerBY - y) / h);
            vertex(out, pose, bx + radius * DX[next], outerBY, rimB);
            vertex(out, pose, ax + radius * DX[i], outerAY, rimA);
            vertex(out, pose, innerAX, innerAY, rimA);
            vertex(out, pose, innerBX, innerBY, rimB);
            vertex(out, pose, innerBX, innerBY, mix(top, bottom, (innerBY - y) / h));
            vertex(out, pose, innerAX, innerAY, mix(top, bottom, (innerAY - y) / h));
            vertex(out, pose, centerX, centerY, middle);
            vertex(out, pose, centerX, centerY, middle);
        }
    }

    private static void vertex(VertexConsumer out, Matrix4f pose, float x, float y, int color) {
        out.vertex(pose, x, y, 0).color(color).endVertex();
    }

    private static int mix(int from, int to, float t) {
        return net.minecraft.util.FastColor.ARGB32.lerp(Mth.clamp(t, 0, 1), from, to);
    }
    private GlassControls() {}
}
