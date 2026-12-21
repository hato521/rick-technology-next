package cn.zzydd.mcmod.rick_technology.client.gun;

import cn.zzydd.mcmod.rick_technology.Diagnostics;
import cn.zzydd.mcmod.rick_technology.api.GunModels;
import cn.zzydd.mcmod.rick_technology.client.api.GunClientModels;
import cn.zzydd.mcmod.rick_technology.client.api.GunModelDefinition;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import cn.zzydd.mcmod.rick_technology.block.entity.CabinetView;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem;
import cn.zzydd.mcmod.rick_technology.util.NbtKeys;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ModelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;

/**
 * 按已烘焙的外壳顶点和动态核心的活动包络确定居中点与等比缩放。柜面同时限制深度，
 * 避免侧看时长枪伸过门框、短枪插入背板。GUI 的剪裁只作最后保险，不拿裁剪替代缩放。
 * 每次烘焙按 ID 懒建一次；不缓存玩家、菜单、区块或真实枪。仅客户端渲染线程使用。
 */
@Mod.EventBusSubscriber(modid="rick_technology",bus=Mod.EventBusSubscriber.Bus.MOD,value=Dist.CLIENT)
public final class CabinetSample {
    private static final Map<CabinetView,CabinetSample> SAMPLES=new HashMap<>();
    private static final CabinetSample ABSENT=new CabinetSample();
    private final ItemStack sample;
    private final CabinetView appearance;
    // 蓝枪是普通 OBJ，没有黄绿枪的可替换型号定义；只保留它实际拥有的模型。
    private final BakedModel iconModel;
    private final GunModelDefinition definition;
    private final Fit full,icon;
    private CabinetSample(){sample=ItemStack.EMPTY;definition=null;iconModel=null;appearance=null;full=icon=null;}

    @SubscribeEvent public static void reload(ModelEvent.BakingCompleted event) {SAMPLES.clear();}

    public static CabinetSample of(CabinetView id) {
        if(id==null)return ABSENT;
        return SAMPLES.computeIfAbsent(id,key->{
            if(key.shell() && !GunModels.supports(key.model(),cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier.RICK))return ABSENT;
            var item=key.shell()?GunModels.shell(key.model()):GunModels.displaySample(key.model());
            if(item.isEmpty())return ABSENT;
            if(item.getItem() instanceof PortalGunItem gun){
                int capacity=gun.tier().defaultFuelCapacity();
                item.getOrCreateTag().putInt(NbtKeys.GUN_PORTAL_FLUID,(int)(capacity*(long)key.light()/5));
            }
            try{
                if(GunModels.BLUE.equals(key.model())){
                    var body=Minecraft.getInstance().getItemRenderer().getItemModelShaper().getItemModel(item);
                    return new CabinetSample(key,item,body,body,null);
                }
                var view=GunClientModels.view(item);
                if(view==null || !key.model().equals(view.definition().id()))return ABSENT;
                return new CabinetSample(key,item,view.body(),view.icon(),view.definition());
            }
            catch(RuntimeException ex) {
                Diagnostics.error("CABINET_SAMPLE_INVALID model={}",key,ex);
                return ABSENT;
            }
        });
    }
    private CabinetSample(CabinetView appearance,ItemStack item,BakedModel body,BakedModel iconModel,
                          @javax.annotation.Nullable GunModelDefinition definition) {
        this.appearance=appearance;
        this.sample=item;this.definition=definition;this.iconModel=iconModel;
        var pose=new PoseStack();
        body.getTransforms().getTransform(ItemDisplayContext.FIXED).apply(false,pose);
        pose.translate(-.5f,-.5f,-.5f);
        full=measure(body,pose.last().pose());
        // 静态小图按原始图标空间测量，蓝枪远近都用自身的 FIXED 变换。
        icon=definition==null?full:measure(iconModel,new Matrix4f());
        Diagnostics.debug("CABINET_SAMPLE_FIT id={} full={} icon={}",appearance.model(),full,icon);
    }

    public boolean available(){return this!=ABSENT;}

    private record Fit(float x,float y,float z,float width,float height,float depth) {
        void center(PoseStack pose,float w,float h,float d,float pitch,float yaw) {
            float cy=Math.abs((float)Math.cos(Math.toRadians(yaw))), sy=Math.abs((float)Math.sin(Math.toRadians(yaw)));
            float cx=Math.abs((float)Math.cos(Math.toRadians(pitch))),sx=Math.abs((float)Math.sin(Math.toRadians(pitch)));
            float rw=cy*width+sy*depth,rz=cy*depth+sy*width;
            float heightLimit=cx*height+sx*rz,depthLimit=cx*rz+sx*height;
            float scale=Math.min(w/rw,Math.min(h/heightLimit,d/depthLimit));
            pose.scale(scale,scale,scale);
            if(pitch!=0)pose.mulPose(Axis.XP.rotationDegrees(pitch));
            if(yaw!=0)pose.mulPose(Axis.YP.rotationDegrees(yaw));
            pose.translate(-x,-y,-z);
        }
    }

    private Fit measure(BakedModel model,Matrix4f matrix){
        var low=new Vector3f(Float.POSITIVE_INFINITY);
        var high=new Vector3f(Float.NEGATIVE_INFINITY);
        var p=new Vector3f();
        var random=RandomSource.create(42);
        for(var pass:model.getRenderPasses(sample,false)){
            for(int dir=-1;dir<6;dir++) {
                random.setSeed(42);
                for(var quad:pass.getQuads(null,dir<0?null:Direction.from3DDataValue(dir),random)) {
                    int[] v=quad.getVertices();
                    int stride=v.length/4;
                    if(stride<3)throw new IllegalArgumentException("Incomplete model vertices");
                    for(int i=0;i<4;i++) {
                        int k=i*stride;
                        p.set(Float.intBitsToFloat(v[k]),Float.intBitsToFloat(v[k+1]),Float.intBitsToFloat(v[k+2]));
                        matrix.transformPosition(p);
                        low.min(p);high.max(p);
                    }
                }
            }
        }
        if(!appearance.shell() && definition!=null && definition.core()!=GunModelDefinition.Core.NONE){
            var m=definition.mounts();
            var core=new Matrix4f(matrix).translate(m.core().x(),m.core().y(),m.core().z())
                    .rotateZ((float)Math.toRadians(m.coreTilt())).scale(m.coreScale());
            for(int i=0;i<8;i++){
                core.transformPosition(p.set((i&1)==0?-.80f:.80f,(i&2)==0?-.21f:2.07f,(i&4)==0?-.80f:.80f));
                low.min(p);high.max(p);
            }
        }
        var mid=new Vector3f(low).add(high).mul(.5f);
        var size=new Vector3f(high).sub(low);
        if(!mid.isFinite()||!size.isFinite()||size.x<0||size.y<0||size.z<0)
            throw new IllegalArgumentException("No measurable vertices");
        return new Fit(mid.x,mid.y,mid.z,Math.max(.001f,size.x),Math.max(.001f,size.y),Math.max(.001f,size.z));
    }

    /** 近景样品和上方单件预览沿用真实外观。目录、远处样品用轻量静态图标，不为 15 个格子运行动态核心。 */
    public void draw(PoseStack pose,MultiBufferSource buffers,int light,float width,float height,float depth,
                     float pitch,float yaw,boolean compact) {
        if(!available())return;
        var mc=Minecraft.getInstance();
        pose.pushPose();
        try {
            if(!compact || definition==null) {
                full.center(pose,width,height,depth,pitch,yaw+180);
                mc.getItemRenderer().renderStatic(sample,ItemDisplayContext.FIXED,light,OverlayTexture.NO_OVERLAY,
                        pose,buffers,mc.level,0);
                return;
            }
            icon.center(pose,width,height,depth,pitch,yaw);
            pose.translate(.5,.5,.5);
            mc.getItemRenderer().render(sample,ItemDisplayContext.NONE,false,pose,buffers,
                    light,OverlayTexture.NO_OVERLAY,iconModel);
            pose.translate(-.5,-.5,-.5);
            if(appearance.shell())return;
            boolean yellow=GunModels.YELLOW.equals(appearance.model());
            float strength=.16f+.168f*appearance.light();
            if(definition.core()==GunModelDefinition.Core.STANDARD)
                CabinetCoreIcon.draw(pose,buffers,definition.mounts(),yellow,strength);
            else if(definition.core()!=GunModelDefinition.Core.NONE)
                GunCoreFallback.draw(pose,buffers,definition.mounts(),yellow,strength,definition.core());
        } finally {pose.popPose();}
    }
}
