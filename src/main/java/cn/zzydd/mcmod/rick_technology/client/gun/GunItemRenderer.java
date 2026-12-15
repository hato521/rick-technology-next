package cn.zzydd.mcmod.rick_technology.client.gun;

import cn.zzydd.mcmod.rick_technology.api.GunMounts;
import cn.zzydd.mcmod.rick_technology.client.ShaderPackState;
import cn.zzydd.mcmod.rick_technology.client.api.RickTechnologyClientApi;
import cn.zzydd.mcmod.rick_technology.item.gun.*;
import cn.zzydd.mcmod.rick_technology.util.NbtKeys;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.*;
import net.minecraft.client.resources.model.*;
import net.minecraft.world.item.*;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.*;
import net.minecraftforge.client.extensions.common.IClientItemExtensions;
import net.minecraftforge.client.model.BakedModelWrapper;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import java.util.LinkedHashMap;
import java.util.Map;

/** Native OBJ and foil passes render to a private batch before the translucent core and green display.
 * The outer ItemRenderer retains its actual hand/context transform for the addon's held-failure smoke. */
public final class GunItemRenderer extends BlockEntityWithoutLevelRenderer {
    private static GunItemRenderer instance;
    private static final GunScreenState SCREEN=new GunScreenState();
    private final MultiBufferSource.BufferSource local=MultiBufferSource.immediate(new BufferBuilder(65536));
    private final Map<Object,Animation> animations=new LinkedHashMap<>(64,.75f,true);
    private final ShaderPackCore[] packedGeometry=new ShaderPackCore[2];
    private Object world;
    private static final int MAX_VISIBLE_CLOCKS=96;
    private static final class Animation {final CoreMotion motion=new CoreMotion();double last;}
    private GunItemRenderer(Minecraft mc){super(mc.getBlockEntityRenderDispatcher(),mc.getEntityModels());}
    public static IClientItemExtensions extension(){
        return new IClientItemExtensions(){
            @Override public BlockEntityWithoutLevelRenderer getCustomRenderer(){
                if(instance==null)instance=new GunItemRenderer(Minecraft.getInstance());return instance;
            }
        };
    }
    static final class Shell extends BakedModelWrapper<BakedModel> {
        private final BakedModel icon;
        Shell(BakedModel baked,BakedModel icon){super(baked);this.icon=icon==null?baked:icon;}
        BakedModel body(boolean gui){return gui?icon:originalModel;}
        @Override public boolean isCustomRenderer(){return true;}
        @Override public BakedModel applyTransform(ItemDisplayContext c,PoseStack p,boolean left) {
            originalModel.getTransforms().getTransform(c).apply(left,p);return this;
        }
    }
    @Mod.EventBusSubscriber(modid="rick_technology",bus=Mod.EventBusSubscriber.Bus.MOD,value=Dist.CLIENT)
    public static final class Models {
        private static net.minecraft.resources.ResourceLocation icon(String color){
            return new net.minecraft.resources.ResourceLocation("rick_technology","item/portal_gun/"+color+"_icon");
        }
        @SubscribeEvent public static void additional(ModelEvent.RegisterAdditional event){event.register(icon("green"));event.register(icon("yellow"));}
        @SubscribeEvent public static void bake(ModelEvent.ModifyBakingResult event){
            for(String color:new String[]{"green","yellow"}){
                var id=new ModelResourceLocation(new net.minecraft.resources.ResourceLocation("rick_technology",color+"_portal_gun"),"inventory");
                var compact=event.getModels().get(icon(color));
                event.getModels().computeIfPresent(id,(key,baked)->baked.isCustomRenderer()?baked:new Shell(baked,compact));
            }
        }
        @SubscribeEvent public static void shaders(RegisterShadersEvent event){CoreRenderer.INSTANCE.register(event);}
    }
    @Mod.EventBusSubscriber(modid="rick_technology",value=Dist.CLIENT)
    public static final class Client {
        @SubscribeEvent public static void tick(TickEvent.ClientTickEvent e){
            if(e.phase==TickEvent.Phase.END){SCREEN.tick();if(instance!=null)instance.resetWorld(Minecraft.getInstance());}
        }
    }
    private void resetWorld(Minecraft mc){
        if(world!=mc.level){animations.clear();world=mc.level;}
    }
    private CoreMotion motion(Minecraft mc,ItemStack stack,PortalGunTier tier,ItemDisplayContext ctx){
        resetWorld(mc);
        int ordinary=stack.hasTag()?stack.getTag().getInt(NbtKeys.GUN_PORTAL_FLUID):0;
        int capacity=tier.defaultFuelCapacity();
        Object id=RickTechnologyClientApi.appearanceIdentity(stack);
        Object key=id==null?stack:id;
        if(id==null&&ctx.firstPerson()&&mc.player!=null){
            // Local vanilla inventory synchronization may replace the stack object without an equip.
            if(mc.player.getMainHandItem()==stack)key=16+2*mc.player.getInventory().selected+tier.ordinal();
            else if(mc.player.getOffhandItem()==stack)key=48+tier.ordinal();
        }
        double now=mc.level==null?System.nanoTime()/1.e9:(mc.level.getGameTime()+mc.getFrameTime())/20.;
        var a=animations.get(key);
        if(a==null){
            if(animations.size()>=MAX_VISIBLE_CLOCKS)animations.remove(animations.keySet().iterator().next());
            a=new Animation();a.motion.start(ordinary,capacity,(System.identityHashCode(stack)&1023)/153.);a.last=now;
            animations.put(key,a);
        }
        a.motion.balance(ordinary,capacity);
        a.motion.advance(Math.max(0,Math.min(.15,now-a.last)));a.last=now;
        return a.motion;
    }
    @Override public void renderByItem(ItemStack stack,ItemDisplayContext ctx,PoseStack pose,MultiBufferSource supplied,int light,int overlay){
        if(!(stack.getItem() instanceof PortalGunItem gun))return;
        var mc=Minecraft.getInstance();var items=mc.getItemRenderer();
        var outer=items.getItemModelShaper().getItemModel(stack);
        if(!(outer instanceof Shell shell))return;
        ctx=RickTechnologyClientApi.appearanceView(stack,ctx);
        boolean icon=ctx==ItemDisplayContext.GUI;
        boolean packed=!icon && ShaderPackState.active();
        // Oculus batches the current hand/world pass. Its source owns both material selection and flush.
        MultiBufferSource buffers=packed?supplied:local;
        pose.pushPose();
        try{
            // The outer item already moved its origin by -.5. Undo that translation only for the inner native draw.
            pose.translate(.5,.5,.5);
            items.render(stack,ItemDisplayContext.NONE,false,pose,buffers,light,overlay,shell.body(icon));
        }finally{pose.popPose();}
        if(!packed)local.endBatch();
        boolean yellow=gun.tier()==PortalGunTier.EVIL_MORTY;
        GunMounts mount=GunMounts.of(yellow);
        var clock=motion(mc,stack,gun.tier(),ctx);
        boolean compact=!ctx.firstPerson();
        if(packed){
            int index=compact?1:0;
            if(packedGeometry[index]==null)packedGeometry[index]=new ShaderPackCore(compact);
            pose.pushPose();
            try{
                pose.translate(mount.core().x(),mount.core().y(),mount.core().z());
                pose.mulPose(com.mojang.math.Axis.ZP.rotationDegrees(mount.coreTilt()));
                float size=mount.coreScale();pose.scale(size,size,size);
                packedGeometry[index].draw(pose,buffers,clock,yellow,light,overlay);
            }finally{pose.popPose();}
        }else if(CoreRenderer.INSTANCE.ready()){
            Matrix4f matrix=new Matrix4f(RenderSystem.getModelViewMatrix()).mul(pose.last().pose())
                    .translate(mount.core().x(),mount.core().y(),mount.core().z()).rotateZ((float)Math.toRadians(mount.coreTilt())).scale(mount.coreScale());
            float lamp=.35f+.65f*Math.max(LightTexture.block(light),LightTexture.sky(light))/15f;
            CoreRenderer.INSTANCE.draw(matrix,RenderSystem.getProjectionMatrix(),clock,yellow,compact,true,lamp,icon);
        }else GunCoreFallback.draw(pose,local,mount,yellow,clock.intensity());
        if(!yellow&&!icon)screen(mc.font,pose,buffers,SCREEN.read(stack,ctx));
        if(!packed && ((!yellow&&!icon)||!CoreRenderer.INSTANCE.ready()))local.endBatch();
    }
    public static void receive(cn.zzydd.mcmod.rick_technology.network.GunScreenPacket packet) {
        SCREEN.receive(packet);
    }
    private static final net.minecraft.resources.ResourceLocation HEAT_ICON = screenTexture("heat");
    private static final net.minecraft.resources.ResourceLocation LOADING_ICON = screenTexture("loading");
    private static final net.minecraft.resources.ResourceLocation PASS_ICON = screenTexture("pass");
    private static final net.minecraft.resources.ResourceLocation IDLE_QUOTE = screenTexture("wubba_lubba_dub_dub");
    private static net.minecraft.resources.ResourceLocation screenTexture(String name) {
        return new net.minecraft.resources.ResourceLocation("rick_technology","textures/item/portal_gun/screen_"+name+".png");
    }
    private static void quad(PoseStack pose,Matrix4f plane,MultiBufferSource buffers,
                             net.minecraft.resources.ResourceLocation texture,float w,float h,float depth,int rgb) {
        frame(pose,plane,buffers,texture,w,h,depth,rgb,0,1);
    }
    private static void frame(PoseStack pose,Matrix4f plane,MultiBufferSource buffers,
                              net.minecraft.resources.ResourceLocation texture,float w,float h,float depth,int rgb,int index,int frames) {
        var ink=buffers.getBuffer(RenderType.entityCutoutNoCull(texture));
        for (int i=0;i<4;i++) {
            float u=i<2?0:1,v=i==0||i==3?0:1;
            ink.vertex(plane,(u-.5f)*w,(v-.5f)*h,depth)
                    .color(rgb>>16&255,rgb>>8&255,rgb&255,255).uv(u,(v+index)/frames)
                    .overlayCoords(net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY)
                    .uv2(LightTexture.FULL_BRIGHT).normal(pose.last().normal(),GunMounts.SCREEN_SIN,GunMounts.SCREEN_COS,0).endVertex();
        }
    }
    private void screen(Font font,PoseStack pose,MultiBufferSource buffers,RickTechnologyClientApi.GunReadout display){
        var c=GunMounts.GREEN_SCREEN_CENTER;
        float width=GunMounts.GREEN_SCREEN_INK_WIDTH,height=GunMounts.GREEN_SCREEN_INK_HEIGHT;
        float cos=GunMounts.SCREEN_COS, sin=GunMounts.SCREEN_SIN;
        var plane=new Matrix4f(pose.last().pose()).translate(c.x(),c.y()+.0015f,c.z())
                .mul(new Matrix4f().m00(0).m01(0).m02(-1).m10(cos).m11(-sin).m12(0).m20(sin).m21(cos).m22(0));
        boolean alarm=display.priority()==RickTechnologyClientApi.ScreenPriority.HIGH;
        // Original 16-frame loop. Dark intervals are [270,400) and [730,930) ms.
        var mc=Minecraft.getInstance();
        boolean result=display.art()==RickTechnologyClientApi.GunGlyph.PASS || display.art()==RickTechnologyClientApi.GunGlyph.WALL;
        double ticks=mc.level==null?0:mc.level.getGameTime()+ (double)mc.getFrameTime();
        long elapsed=Math.max(0,(long)((ticks-display.startTick())*50));
        long phase=result?Math.min(elapsed,1069):(long)(ticks*50)%1070;
        boolean dark=(alarm || result) && (phase>=270 && phase<400 || phase>=730 && phase<930);
        // Only the exposed glass receives ink. Blink only the emissive ink.
        if (dark) return;
        int ink=alarm || display.art()==RickTechnologyClientApi.GunGlyph.WALL?0xfffa4944:0xff34ffbd;
        if (display.art()==RickTechnologyClientApi.GunGlyph.LOADING) {
            frame(pose,plane,buffers,LOADING_ICON,height,height,0,ink,(int)((elapsed/50)%18),18);
            return;
        }
        if (display.art()==RickTechnologyClientApi.GunGlyph.PASS) {
            frame(pose,plane,buffers,PASS_ICON,height,height,0,ink,(int)Math.min(3,elapsed/25),4);
            return;
        }
        if (display.art()==RickTechnologyClientApi.GunGlyph.WALL) {
            quad(pose,plane,buffers,cn.zzydd.mcmod.rick_technology.client.api.UnavailableIcon.TEXTURE,height,height,0,ink);
            return;
        }
        if (display.art()==RickTechnologyClientApi.GunGlyph.NO_FLUID) display=RickTechnologyClientApi.GunReadout.text("NO FLUID");
        if (display.art()==RickTechnologyClientApi.GunGlyph.NO_POWER) display=RickTechnologyClientApi.GunReadout.text("NO FE");
        if (display.art()==RickTechnologyClientApi.GunGlyph.JAMMED) display=RickTechnologyClientApi.GunReadout.text("JAMMED");
        if (display.art()==RickTechnologyClientApi.GunGlyph.ICON) {
            // The two-column quote uses the exposed glass width to keep every letter legible.
            float iconWidth=IDLE_QUOTE.equals(display.texture())?width:height;
            quad(pose,plane,buffers,display.texture(),iconWidth,height,0,ink);
        }else if (display.art()==RickTechnologyClientApi.GunGlyph.UNAVAILABLE || display.art()==RickTechnologyClientApi.GunGlyph.OVERHEATED) {
            var texture=display.art()==RickTechnologyClientApi.GunGlyph.OVERHEATED ? HEAT_ICON :
                    cn.zzydd.mcmod.rick_technology.client.api.UnavailableIcon.TEXTURE;
            quad(pose,plane,buffers,texture,height,height,0,ink);
        }else if(display.art()==RickTechnologyClientApi.GunGlyph.SLEEP){
            for(int i=0;i<3;i++){
                float size=.0125f+.002f*i;
                // Leftmost baseline at the bottom, rightmost glyph at the top, all inside the same ink box.
                float top=(1-i*.5f)*(height-font.lineHeight*size)-height*.5f;
                float x=(i-1)*width*.32f-font.width("z")*size*.5f;
                var glyph=new Matrix4f(plane).translate(x,top,0).scale(size);
                text(font,buffers,glyph,"z",0,0,ink);
            }
        }else{
            boolean two=!display.second().isEmpty();
            int widest=Math.max(1,Math.max(font.width(display.first()),font.width(display.second())));
            float scale=Math.min(width/widest,Math.min(.026f,height/(font.lineHeight*(two?2:1))));
            plane.scale(scale);
            text(font,buffers,plane,display.first(),-font.width(display.first())/2f,-font.lineHeight*(two?1f:.5f),ink);
            if(two)text(font,buffers,plane,display.second(),-font.width(display.second())/2f,0,ink);
        }
    }
    private static void text(Font font,MultiBufferSource buffers,Matrix4f plane,String line,float x,float y,int ink){
        font.drawInBatch(line,x,y,ink,false,plane,buffers,Font.DisplayMode.NORMAL,0,LightTexture.FULL_BRIGHT);
    }
}
