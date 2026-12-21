package cn.zzydd.mcmod.rick_technology.client.api;

import cn.zzydd.mcmod.rick_technology.api.GunModels;
import cn.zzydd.mcmod.rick_technology.api.GunMounts;
import cn.zzydd.mcmod.rick_technology.api.GunMounts.Point;
import cn.zzydd.mcmod.rick_technology.client.api.GunInspectionClip.Key;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import java.util.List;

/** 本体自己的三个真实接入例子。经典款展示可选枪屏，拼装款展示独立外壳、罐体与检视。 */
final class BuiltinGunModels {
    private BuiltinGunModels() {}

    static final GunModelDefinition CLASSIC = GunModelDefinition.builder(GunModels.CLASSIC)
            .body(inventory("green")).icon(asset("green_icon")).mounts(GunMounts.GREEN)
            .screen(new GunScreenSurface(inkCenter(),new Point(0,0,-1),
                            new Point(GunMounts.SCREEN_COS,-GunMounts.SCREEN_SIN,0)),
                    new GunScreenSurface.Area(GunMounts.GREEN_SCREEN_INK_WIDTH,GunMounts.GREEN_SCREEN_INK_HEIGHT))
            .build();

    static final GunModelDefinition YELLOW = GunModelDefinition.builder(GunModels.YELLOW)
            .body(inventory("yellow")).icon(asset("yellow_icon")).mounts(GunMounts.YELLOW).build();

    static final GunModelDefinition GARAGE = GunModelDefinition.builder(GunModels.GARAGE)
            .body(asset("garage/body")).icon(asset("garage/icon"))
            .mounts(new GunMounts(new Point(-.40f,.67f,.50f),new Point(.88f,.18f,.50f),
                    new Point(.335f,1.075f,.50f),-21,.256f))
            // 沿用斜支架。经典底座局部底面位于 -0.20，正好包住支架顶端。
            .core(GunModelDefinition.Core.STANDARD)
            .spin(new GunSpinProfile(46,-.25f,-1.05f))
            // 先侧看金属板，再翻到外露线路，最后把倾斜的核心抬近视线。没有屏幕。
            .inspection(new GunInspectionClip(List.of(
                    new Key(0,0,0,0,0,0,0),
                    new Key(8,.035f,-.024f,-.045f,-5,12,8),
                    new Key(20,.056f,-.015f,.064f,4,50,-6),
                    new Key(28,.05f,.008f,.097f,9,55,-3),
                    new Key(38,.042f,0,.098f,5,47,2),
                    new Key(53,-.055f,-.03f,.028f,-4,-8,11),
                    new Key(66,-.16f,-.025f,.082f,10,-67,4),
                    new Key(74,-.17f,-.03f,.104f,7,-64,8),
                    new Key(90,-.014f,-.034f,.119f,33,24,15),
                    new Key(99,.010f,-.039f,.126f,31,30,17),
                    new Key(107,.018f,-.041f,.041f,16,12,9))))
            .build();

    private static Point inkCenter() {
        var c = GunMounts.GREEN_SCREEN_CENTER;
        return new Point(c.x(),c.y()+.0015f,c.z());
    }
    private static ResourceLocation inventory(String color) {
        return new ModelResourceLocation(new ResourceLocation("rick_technology", color+"_portal_gun"),"inventory");
    }
    private static ResourceLocation asset(String path) {
        return new ResourceLocation("rick_technology","item/portal_gun/"+path);
    }
}
