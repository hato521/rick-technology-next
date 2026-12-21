package cn.zzydd.mcmod.rick_technology.client.screen;

import net.minecraft.Util;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

/** 只在服务端确认实例已消失后绘制。错位仅限纸上的两行地址，作者、留言和照片仍是原样。 */
final class LostAddress {
    private static final String GLYPHS = "0A72X$3?4E5#9F&8C%6B";
    private long frame = -1;
    private String dimension = "", coordinates = "";

    void draw(GuiGraphics g,Font font,int x,int dimensionY,int coordsY,int width) {
        long ms = Util.getMillis();
        // 故障字符以固定低频替换，不跟显示帧率一起加速。短促的撕裂之间保留静止间隔。
        long step = ms / 145;
        if (step != frame) {
            frame = step;
            dimension = noise((int)step,13,6);
            coordinates = noise((int)step+371,29,9);
        }
        int phase = (int)(ms % 1780);
        line(g,font,dimension,x,dimensionY,Math.min(width,84),phase);
        line(g,font,coordinates,x,coordsY,Math.min(width,179),(phase+86)%1780);
    }

    private static String noise(int n,int size,int group) {
        var s = new StringBuilder(size);
        for (int i=0;i<size;i++) {
            n = n * 1664525 + 1013904223;
            s.append(i%group==group-1 ? ' ' : GLYPHS.charAt((n>>>16)%GLYPHS.length()));
        }
        return s.toString();
    }

    private static void line(GuiGraphics g,Font font,String text,int x,int y,int w,int phase) {
        int dx = phase < 94 ? 3 : phase < 180 ? -2 : 0;
        int band = (phase/38)%6;
        g.fill(x-2,y-1,x+w+1,y+9,0x17a3473c);
        g.enableScissor(x-2,y-1,x+w+1,y+10);
        try {
            g.drawString(font,text,x-1,y,0x9043a69e,false);
            g.drawString(font,text,x+1,y,0x89c04068,false);
            g.drawString(font,text,x,y,0xff4b313c,false);
            if (dx != 0) {
                g.enableScissor(x-2,y+band,x+w+1,y+band+3);
                try {
                    g.fill(x-2,y+band,x+w+1,y+band+3,0xffe6cfae);
                    g.drawString(font,text,x+dx,y,0xff902552,false);
                } finally { g.disableScissor(); }
            }
        } finally { g.disableScissor(); }
    }
}
