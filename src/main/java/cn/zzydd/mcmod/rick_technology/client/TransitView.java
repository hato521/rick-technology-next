package cn.zzydd.mcmod.rick_technology.client;

import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterShadersEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.opengl.GL30;

import java.io.IOException;

/** Sample the already rendered local scene. Only the edges refract, before HUD and crosshair are drawn. */
@Mod.EventBusSubscriber(modid=RickPortalTechnology.MOD_ID, value=Dist.CLIENT)
public final class TransitView {
    private static ShaderInstance shader;
    private static TextureTarget copy;
    private TransitView() {}

    @Mod.EventBusSubscriber(modid=RickPortalTechnology.MOD_ID, value=Dist.CLIENT, bus=Mod.EventBusSubscriber.Bus.MOD)
    public static final class Programs {
        @SubscribeEvent public static void load(RegisterShadersEvent e) throws IOException {
            e.registerShader(new ShaderInstance(e.getResourceProvider(),"rick_technology:transit_view",
                    DefaultVertexFormat.POSITION_TEX), value -> shader = value);
        }
    }

    @SubscribeEvent public static void draw(RenderGuiEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (shader == null || !mc.options.getCameraType().isFirstPerson()) return;
        var effect = PortalTransitClient.forActor(mc.getCameraEntity());
        if (effect == null) return;
        var main = mc.getMainRenderTarget();
        var gui = event.getGuiGraphics();
        gui.flush();
        if (copy == null) copy = new TextureTarget(main.width, main.height, false, Minecraft.ON_OSX);
        else if (copy.width != main.width || copy.height != main.height) copy.resize(main.width, main.height, Minecraft.ON_OSX);
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, main.frameBufferId);
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, copy.frameBufferId);
        GL30.glBlitFramebuffer(0,0,main.width,main.height,0,0,copy.width,copy.height,GL30.GL_COLOR_BUFFER_BIT,GL30.GL_NEAREST);
        main.bindWrite(true);
        int color = effect.packet().color();
        shader.safeGetUniform("Transit").set(effect.age(event.getPartialTick()),effect.strength(),(float)main.width/main.height);
        shader.safeGetUniform("Tint").set(((color>>16)&255)/255F,((color>>8)&255)/255F,(color&255)/255F);
        // Match the vanilla GUI shader blend declaration. Switching blend modes inside the
        // next vignette draw would overwrite its ZERO / ONE_MINUS_SRC_COLOR darkening factors.
        var previousShader = RenderSystem.getShader();
        int previousTexture = RenderSystem.getShaderTexture(0);
        RenderSystem.setShader(() -> shader);
        RenderSystem.setShaderTexture(0, copy.getColorTextureId());
        var matrix = gui.pose().last().pose();
        var builder = Tesselator.getInstance().getBuilder();
        builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        int w = gui.guiWidth(), h = gui.guiHeight();
        builder.vertex(matrix,0,0,0).uv(0,1).endVertex();
        builder.vertex(matrix,0,h,0).uv(0,0).endVertex();
        builder.vertex(matrix,w,h,0).uv(1,0).endVertex();
        builder.vertex(matrix,w,0,0).uv(1,1).endVertex();
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        BufferUploader.drawWithShader(builder.end());
        RenderSystem.setShaderTexture(0, previousTexture);
        RenderSystem.setShader(() -> previousShader);
        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
    }

    static void release() {
        if (copy != null) { copy.destroyBuffers(); copy = null; }
    }
}
