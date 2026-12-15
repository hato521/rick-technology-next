package cn.zzydd.mcmod.rick_technology.client.screen;

import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Keep vanilla's drawing, input coordinates, tooltips and 18-pixel inventory slots on the same grid. */
@Mod.EventBusSubscriber(modid=RickPortalTechnology.MOD_ID,value=Dist.CLIENT)
final class ConsoleViewport {
    static final double WIDTH_FRACTION=.79, HEIGHT_FRACTION=.85;
    static final int MIN_WIDTH=312, MIN_HEIGHT=232;
    private static Screen active;
    private static double originalScale, panelScale;
    private static int windowWidth,windowHeight;

    static void fit(Screen screen) {
        var mc=Minecraft.getInstance();
        if(mc.screen!=screen)return;
        var window=mc.getWindow();
        int w=window.getWidth(),h=window.getHeight();
        if(w<=0 || h<=0)return;
        if(active!=screen || window.getGuiScale()!=panelScale || w!=windowWidth || h!=windowHeight)
            originalScale=window.getGuiScale();
        active=screen;windowWidth=w;windowHeight=h;
        double desired=Math.min(originalScale, Math.min(w*WIDTH_FRACTION/MIN_WIDTH,h*HEIGHT_FRACTION/MIN_HEIGHT));
        // Unifont's single-pixel CJK strokes can disappear on a fractional GUI grid.
        int fits=Math.min(w/(MIN_WIDTH+4),h/(MIN_HEIGHT+4));
        panelScale=fits>0?Math.min(fits,Math.max(1,Math.round(desired))):desired;
        window.setGuiScale(panelScale);
        screen.width=window.getGuiScaledWidth();
        screen.height=window.getGuiScaledHeight();
    }

    @SubscribeEvent public static void closing(ScreenEvent.Closing event) {
        if(active==null || event.getScreen()!=active)return;
        var window=Minecraft.getInstance().getWindow();
        if(window.getGuiScale()==panelScale)window.setGuiScale(originalScale);
        active=null;
    }
    private ConsoleViewport(){}
}
