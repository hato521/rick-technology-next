package cn.zzydd.mcmod.rick_technology.client.api;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/** One pixel circle-and-slash shared by the management row and the green gun's locked display. */
public final class UnavailableIcon {
    public static final ResourceLocation TEXTURE=new ResourceLocation("rick_technology","textures/gui/unavailable.png");
    public static final int SIZE=10;
    private UnavailableIcon(){}
    public static void draw(GuiGraphics g,int x,int y,int argb){
        float[] tint=RenderSystem.getShaderColor();
        float r=tint[0],green=tint[1],b=tint[2],a=tint[3];
        g.setColor((argb>>16&255)/255f,(argb>>8&255)/255f,(argb&255)/255f,(argb>>>24)/255f);
        try{g.blit(TEXTURE,x,y,0,0,SIZE,SIZE,SIZE,SIZE);}
        finally{g.setColor(r,green,b,a);}
    }
}
