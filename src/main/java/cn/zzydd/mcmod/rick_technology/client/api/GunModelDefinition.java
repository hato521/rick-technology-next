package cn.zzydd.mcmod.rick_technology.client.api;

import cn.zzydd.mcmod.rick_technology.Diagnostics;
import cn.zzydd.mcmod.rick_technology.api.GunMounts;
import cn.zzydd.mcmod.rick_technology.api.GunModels;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import javax.annotation.Nullable;
import java.util.Objects;

/**
 * 一套不可变的模型、定位及动作定义。模型 ID 不随资源包变更。外壳使用普通烘焙模型，
 * 禁止把指向本体自定义渲染器的物品本身当成外壳。body 与 icon 共用坐标系。
 * @see GunClientModels#register
 */
public record GunModelDefinition(ResourceLocation id, ResourceLocation body, ResourceLocation icon,
                                 GunMounts mounts, Core core, @Nullable GunScreenSurface screen,
                                 @Nullable GunScreenSurface.Area area, @Nullable GunInspectionClip inspection,
                                 GunSpinProfile spin) {
    /** STANDARD 含原底座和罩；CYLINDER 使用模型自带上下盖；
     * ENERGY_ONLY 仅绘制动态能量，由作者在模型中提供容器；NONE 完全使用外壳。 */
    public enum Core { STANDARD, CYLINDER, ENERGY_ONLY, NONE }

    public GunModelDefinition {
        GunModels.requireId(id);
        // 本体黄绿两套原生物品壳来自物品注册表，其余均须是会被 RegisterAdditional 加载的普通资源。
        if (!(body instanceof ModelResourceLocation && (id.equals(GunModels.CLASSIC)||id.equals(GunModels.YELLOW))))
            GunModels.requireId(body);
        if (icon!=null && icon!=body) GunModels.requireId(icon);
        Objects.requireNonNull(mounts);
        Objects.requireNonNull(core);
        Objects.requireNonNull(spin);
        if (icon == null) icon = body;
        if (!finite(mounts.muzzle()) || !finite(mounts.grip()) || !finite(mounts.core())
                || !(Math.abs(mounts.coreTilt()) <= 36000) || !(mounts.coreScale() >= .0001f && mounts.coreScale() <= 64))
            throw new IllegalArgumentException("Invalid model mounts " + id);
        if ((screen != null || area != null) && (screen == null || !screen.valid(area))) {
            Diagnostics.warn("GUN_MODEL_SCREEN_DISABLED model={} surface={} area={}",id,screen,area);
            screen = null;
            area = null;
        }
    }
    private static boolean finite(GunMounts.Point p) {
        return p != null && Math.abs(p.x())<=64 && Math.abs(p.y())<=64 && Math.abs(p.z())<=64;
    }

    /** 每次资源重载都创建一套新的实例，包括复用的型号。动作宿主可以据此废弃上轮的握姿矩阵。 */
    GunModelDefinition forBake() {
        return new GunModelDefinition(id,body,icon,mounts,core,screen,area,inspection,spin);
    }

    public static Builder builder(ResourceLocation id) { return new Builder(id); }

    /** 只需指定外壳和挂点。省略 icon 时共用完整外壳；无屏、默认转枪和宿主检视均无需额外代码。 */
    public static final class Builder {
        private final ResourceLocation id;
        private ResourceLocation body,icon;
        private GunMounts mounts;
        private Core core = Core.STANDARD;
        private GunScreenSurface screen;
        private GunScreenSurface.Area area;
        private GunInspectionClip inspection;
        private GunSpinProfile spin = GunSpinProfile.DEFAULT;

        private Builder(ResourceLocation id) { this.id = id; }
        public Builder body(ResourceLocation value) { body=value; return this; }
        public Builder icon(ResourceLocation value) { icon=value; return this; }
        public Builder mounts(GunMounts value) { mounts=value; return this; }
        public Builder core(Core value) { core=value; return this; }
        /** 只声明几何，复用本体既有选页、告警和旁观规则；新增页内容另见 registerGunScreen。 */
        public Builder screen(GunScreenSurface surface, GunScreenSurface.Area bounds) {
            screen=surface; area=bounds; return this;
        }
        public Builder inspection(GunInspectionClip clip) { inspection=clip; return this; }
        public Builder spin(GunSpinProfile value) { spin=value; return this; }
        public GunModelDefinition build() {return new GunModelDefinition(id,body,icon,mounts,core,screen,area,inspection,spin);}
    }
}
