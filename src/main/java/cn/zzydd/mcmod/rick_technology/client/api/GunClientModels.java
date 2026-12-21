package cn.zzydd.mcmod.rick_technology.client.api;

import cn.zzydd.mcmod.rick_technology.Diagnostics;
import cn.zzydd.mcmod.rick_technology.api.GunModels;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ModelEvent;
import net.minecraftforge.client.model.BakedModelWrapper;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 【外观扩展 2/2 · 仅物理客户端】在模组构造期间，先 GunModels.register 再 register。
 * 不要等到第一次模型烘焙，也不要在每次资源重载时重新注册。完整例子见 BuiltinGunModels。
 * @see GunModels
 * @see GunModelDefinition
 */
@Mod.EventBusSubscriber(modid="rick_technology",bus=Mod.EventBusSubscriber.Bus.MOD,value=Dist.CLIENT)
public final class GunClientModels {
    private GunClientModels() {}
    private static final Map<ResourceLocation,GunModelDefinition> DEFINITIONS = new LinkedHashMap<>();
    private static boolean frozen;
    static {
        register(BuiltinGunModels.CLASSIC);
        register(BuiltinGunModels.YELLOW);
        register(BuiltinGunModels.GARAGE);
    }

    /** body、icon 是普通模型资源位置，如 example:item/portal_gun/lab，省略 models/ 和 .json。 */
    public static synchronized void register(GunModelDefinition definition) {
        var id = definition.id();
        if (frozen) throw new IllegalStateException("Register gun models before the first model reload: " + id);
        if (!GunModels.supports(id,PortalGunTier.RICK) && !GunModels.supports(id,PortalGunTier.EVIL_MORTY))
            throw new IllegalArgumentException("Register the common gun model first: " + id);
        if (DEFINITIONS.putIfAbsent(id,definition) != null)
            throw new IllegalArgumentException("Duplicate client gun model " + id);
    }

    @SubscribeEvent public static synchronized void additional(ModelEvent.RegisterAdditional event) {
        frozen = true;
        for (var model : DEFINITIONS.values()) {
            if (!(model.body() instanceof ModelResourceLocation)) event.register(model.body());
            if (model.icon() != model.body() && !(model.icon() instanceof ModelResourceLocation)) event.register(model.icon());
        }
    }

    @SubscribeEvent public static synchronized void bake(ModelEvent.ModifyBakingResult event) {
        // 烘焙可能在工作线程执行。每轮只往本轮事件的模型表写不可变包装，不抓取客户端或沿用旧烘焙缓存。
        var models = event.getModels();
        // Forge 47 可以为缺失的独立模型烘焙新的紫黑占位体，不能只比较烘焙后对象的身份。
        var bakery = event.getModelBakery();
        var missing = bakery.getModel(ModelBakery.MISSING_MODEL_LOCATION);
        var views = new HashMap<ResourceLocation,Baked>();
        for (var definition : DEFINITIONS.values()) {
            var body = models.get(definition.body());
            if (body == null || body.isCustomRenderer() || bakery.getModel(definition.body()) == missing) {
                Diagnostics.warn("GUN_MODEL_MISSING model={} body={}",definition.id(),definition.body());
                continue;
            }
            var icon = models.get(definition.icon());
            if (icon == null || icon.isCustomRenderer() || bakery.getModel(definition.icon()) == missing) {
                Diagnostics.warn("GUN_MODEL_ICON_FALLBACK model={} icon={}",definition.id(),definition.icon());
                icon = body;
            }
            views.put(definition.id(),new Baked(definition.forBake(),body,icon));
        }
        install(models,views,PortalGunTier.RICK,BuiltinGunModels.CLASSIC);
        install(models,views,PortalGunTier.EVIL_MORTY,BuiltinGunModels.YELLOW);
        Diagnostics.debug("GUN_MODELS_BAKED available={}",views.keySet());
    }

    private static void install(Map<ResourceLocation,BakedModel> models,Map<ResourceLocation,Baked> views,
                                PortalGunTier tier,GunModelDefinition base) {
        var original = views.get(base.id());
        if (original == null) return;
        Map<ResourceLocation,Shell> choices = new HashMap<>();
        views.forEach((id,view)->{
            if (!base.id().equals(id) && GunModels.supports(id,tier))
                choices.put(id,new Shell(view,Map.of()));
        });
        var shell=new Shell(original,Map.copyOf(choices));
        models.put(base.body(),shell);
        // 空壳共用外观和握姿，渲染器按物品类型省去液芯和小屏，无需第三方再注册一套贴图。
        if(tier==PortalGunTier.RICK)
            models.put(new ModelResourceLocation(new ResourceLocation("rick_technology","gun_shell"),"inventory"),shell);
    }

    /** 只在当前绘制使用；资源重载后通过实物栈重新取得。 */
    public record Baked(GunModelDefinition definition,BakedModel body,BakedModel icon) {}

    /** 原版物品渲染和主附属姿态均从同一栈、同一烘焙表解析。不可持有“最后一把枪”的全局状态。 */
    @Nullable public static Baked view(ItemStack stack) {
        var root = Minecraft.getInstance().getItemRenderer().getItemModelShaper().getItemModel(stack);
        return root instanceof Shell shell ? shell.select(stack).view : null;
    }

    /** 仅供已有的黄绿枪绘制、持握和动作查询。缺少资源时，动作和外壳共同退回原款。 */
    public static GunModelDefinition resolve(ItemStack stack) {
        var baked = view(stack);
        if (baked != null) return baked.definition();
        return stack.getItem() instanceof PortalGunItem gun && gun.tier()==PortalGunTier.EVIL_MORTY
                ? BuiltinGunModels.YELLOW : BuiltinGunModels.CLASSIC;
    }

    /** 主附属特殊姿态的起止点与原生手势共用 display 变换。外层已处理的居中平移不在这里重复。 */
    public static void applyTransform(ItemStack stack, ItemDisplayContext context, PoseStack pose, boolean left) {
        var root = Minecraft.getInstance().getItemRenderer().getItemModelShaper().getItemModel(stack);
        if (root instanceof Shell shell) shell.select(stack).applyTransform(context,pose,left);
        else root.getTransforms().getTransform(context).apply(left,pose);
    }

    private static final class Shell extends BakedModelWrapper<BakedModel> {
        private final Baked view;
        private final Map<ResourceLocation,Shell> choices;
        // Forge 在 applyTransform 之前解析物品覆盖。此处选中型号，转枪和检视取得的就是对应外壳矩阵。
        private final ItemOverrides overrides = new ItemOverrides() {
            @Override public BakedModel resolve(BakedModel original,ItemStack stack,@Nullable ClientLevel world,
                                                @Nullable LivingEntity entity,int seed) {
                return select(stack);
            }
        };

        Shell(Baked view,Map<ResourceLocation,Shell> choices) {
            super(view.body());
            this.view = view;
            this.choices = choices;
        }
        Shell select(ItemStack stack) {
            return choices.isEmpty() ? this : choices.getOrDefault(GunModels.id(stack),this);
        }
        @Override public ItemOverrides getOverrides() { return overrides; }
        @Override public boolean isCustomRenderer() { return true; }
        @Override public BakedModel applyTransform(ItemDisplayContext c,PoseStack p,boolean left) {
            originalModel.getTransforms().getTransform(c).apply(left,p);
            return this;
        }
    }
}
