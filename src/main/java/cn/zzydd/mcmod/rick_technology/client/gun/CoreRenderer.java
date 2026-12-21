package cn.zzydd.mcmod.rick_technology.client.gun;

import cn.zzydd.mcmod.rick_technology.client.api.GunModelDefinition.Core;
import net.minecraft.world.item.ItemDisplayContext;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexBuffer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import cn.zzydd.mcmod.rick_technology.Diagnostics;
import net.minecraftforge.client.event.RegisterShadersEvent;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import java.io.IOException;

/** The isolated scene calls this with a mount matrix; it has no dependency on a gun or a save. */
public final class CoreRenderer implements AutoCloseable {
    public static final CoreRenderer INSTANCE=new CoreRenderer();
    private final CoreGeometry[] meshes=new CoreGeometry[2];
    private ShaderInstance shader;
    private static final ResourceLocation FOLDS=new ResourceLocation("rick_technology","textures/item/portal_gun/folds.png");

    void register(RegisterShadersEvent e) {
        try {
            e.registerShader(new ShaderInstance(e.getResourceProvider(),"rick_technology:gun_core",CoreGeometry.FORMAT),
                    compiled -> { close(); shader=compiled; Diagnostics.debug("GUN_CORE_SHADER_READY"); });
        } catch(IOException failure) {
            close(); shader=null;
            Diagnostics.error("GUN_CORE_SHADER_UNAVAILABLE using vanilla chamber material",failure);
        }
    }
    public boolean ready(){return shader!=null;}

    public void draw(Matrix4f mount,Matrix4f projection,CoreMotion clock,boolean yellow,boolean compact,boolean shell,float light) {
        draw(mount,projection,clock,yellow,compact,Core.STANDARD,light,ItemDisplayContext.NONE,shell);
    }
    void draw(Matrix4f mount,Matrix4f projection,CoreMotion clock,boolean yellow,boolean compact,Core core,float light,ItemDisplayContext context) {
        draw(mount,projection,clock,yellow,compact,core,light,context,core!=Core.ENERGY_ONLY);
    }
    private void draw(Matrix4f mount,Matrix4f projection,CoreMotion clock,boolean yellow,boolean compact,Core core,
                      float light,ItemDisplayContext context,boolean shell) {
        if(shader==null)return;
        int index=compact?1:0;
        if(meshes[index]==null)meshes[index]=new CoreGeometry(compact);
        CoreGeometry geometry=meshes[index];
        boolean depth=GL11.glIsEnabled(GL11.GL_DEPTH_TEST), cull=GL11.glIsEnabled(GL11.GL_CULL_FACE);
        boolean blend=GL11.glIsEnabled(GL11.GL_BLEND), writing=GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        int src=GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB), dst=GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        int srcAlpha=GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA), dstAlpha=GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        int previousTexture=RenderSystem.getShaderTexture(0);
        try {
            RenderSystem.enableDepthTest();
            RenderSystem.disableCull();
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.setShaderTexture(0,FOLDS);
            shader.safeGetUniform("Time").set(clock.waveTime());
            shader.safeGetUniform("FoldCycle").set(clock.foldCycle());
            shader.safeGetUniform("Strength").set(clock.intensity());
            shader.safeGetUniform("Ages").set(clock.ages);
            shader.safeGetUniform("Seeds").set(clock.seeds);
            shader.safeGetUniform("Light").set(light);
            shader.safeGetUniform("Cylinder").set(core==Core.CYLINDER?1:0);
            specimen(geometry,mount,projection,yellow?1:0,shell,compact,context,core);
        } finally {
            VertexBuffer.unbind();
            RenderSystem.setShaderTexture(0,previousTexture);
            RenderSystem.depthMask(writing);
            if(cull)RenderSystem.enableCull();else RenderSystem.disableCull();
            if(!depth)RenderSystem.disableDepthTest();
            RenderSystem.blendFuncSeparate(src,dst,srcAlpha,dstAlpha);
            if(!blend)RenderSystem.disableBlend();
        }
    }
    private void specimen(CoreGeometry geometry,Matrix4f mount,Matrix4f projection,float gold,boolean shell,boolean compact,ItemDisplayContext context,Core core) {
        boolean icon=context==ItemDisplayContext.GUI;
        shader.safeGetUniform("Gold").set(gold);
        RenderSystem.depthMask(true);
        if(core==Core.STANDARD)layer(geometry.socket,0,mount,projection);
        var outer=core==Core.CYLINDER?geometry.cylinder:geometry.glass;
        RenderSystem.depthMask(false);
        if(shell&&!icon)layer(outer,3,mount,projection);
        RenderSystem.depthMask(true);
        layer(geometry.nucleus,1,mount,projection);
        layer(geometry.strands,2,mount,projection);
        RenderSystem.depthMask(false);
        if(!compact)layer(geometry.strands,5,mount,projection);
        if(!icon)layer(geometry.nucleus,6,mount,projection);
        // 展示框有时在物品后提交背板。罐壁背面可能已经穿过背板，仅在画完内部后写入正面深度。
        if(context==ItemDisplayContext.FIXED && core==Core.CYLINDER)RenderSystem.depthMask(true);
        if(shell)layer(outer,4,mount,projection);
    }
    private void layer(VertexBuffer mesh,int part,Matrix4f matrix,Matrix4f projection) {
        shader.safeGetUniform("Part").set(part);
        mesh.bind(); mesh.drawWithShader(matrix,projection,shader);
    }
    @Override public void close(){for(int i=0;i<meshes.length;i++)if(meshes[i]!=null){meshes[i].close();meshes[i]=null;}}
}
