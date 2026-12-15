package cn.zzydd.mcmod.rick_technology.client.screen;

import cn.zzydd.mcmod.rick_technology.Diagnostics;
import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterShadersEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL30;

import java.io.IOException;

/** Panel lenses sample the world. A floating sheet has its own capture of the dimmed console below it. */
public final class GlassMaterial {
    private static final Backdrop scene = new Backdrop(2);
    private static final Backdrop console = new Backdrop(4);
    private static ShaderInstance material;
    private static long frame;
    private static boolean attempted;
    private static boolean tracking;

    private static final class Backdrop {
        final int reduction;
        final int[] viewport = new int[4];
        TextureTarget target;
        long captured = -1;
        boolean failed;

        Backdrop(int reduction) { this.reduction = reduction; }

        // One small blur pyramid per capture, shared by the full panel and every control.
        // The rim can still sample the sharp base level. Never change the game's own colour texture.
        void filter(boolean resized) {
            int previous = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            try {
                GlStateManager._bindTexture(target.getColorTextureId());
                if (resized) {
                    GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_MAX_LEVEL, 2);
                    GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR_MIPMAP_LINEAR);
                }
                GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D);
            } finally {
                GlStateManager._bindTexture(previous);
            }
        }

        void releaseWhenIdle() {
            if (target == null || frame - captured <= 120) return;
            int read = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
            int draw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
            target.destroyBuffers();
            target = null;
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, read);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, draw);
        }
    }

    private GlassMaterial() {}

    @Mod.EventBusSubscriber(modid = RickPortalTechnology.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class Programs {
        @SubscribeEvent
        public static void register(RegisterShadersEvent event) {
            if(material!=null)material.close();
            material = null;
            attempted=false;
            scene.failed = console.failed = false;
        }
    }

    @SubscribeEvent
    public static void advanceFrame(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        ++frame;
        if(!ConsoleAppearance.glass())frame+=121;
        // Keep the world texture warm across subpages. A closed sheet relinquishes its own texture.
        scene.releaseWhenIdle();
        console.releaseWhenIdle();
        if(scene.target==null && console.target==null){
            MinecraftForge.EVENT_BUS.unregister(GlassMaterial.class);
            tracking=false;
        }
    }

    /** Call at the start of a participating screen, before painting its chrome. */
    public static void begin(GuiGraphics graphics) {
        if(!ConsoleAppearance.glass())return;
        // The classic UI needs neither a GPU program nor an idle render-tick listener.
        if(!attempted){
            attempted=true;
            try{
                material=new ShaderInstance(Minecraft.getInstance().getResourceManager(),"rick_technology:console_glass",DefaultVertexFormat.POSITION_TEX);
            }catch(IOException|RuntimeException failure){
                Diagnostics.warn("[ConsoleGlass] Material unavailable; using shaded panels",failure);
            }
        }
        if(material!=null && !tracking){
            MinecraftForge.EVENT_BUS.register(GlassMaterial.class);
            tracking=true;
        }
        capture(graphics, scene);
    }

    private static void capture(GuiGraphics graphics, Backdrop source) {
        if (source.captured == frame || material == null || source.failed) return;
        graphics.flush();
        int read = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int draw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int[] viewport = source.viewport;
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
        int width = viewport[2], height = viewport[3];
        if (width < 1 || height < 1) return;
        boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
        try {
            if (scissor) RenderSystem.disableScissor();
            // Multisample resolve requires equal rectangles. Ordinary GUI captures can downsample immediately.
            boolean multisampled = GL11.glGetInteger(GL13.GL_SAMPLES) > 1;
            int targetWidth = multisampled ? width : Math.max(1, width / source.reduction);
            int targetHeight = multisampled ? height : Math.max(1, height / source.reduction);
            boolean resized = source.target == null || source.target.width != targetWidth || source.target.height != targetHeight;
            if (resized) {
                if (source.target == null) source.target = new TextureTarget(targetWidth, targetHeight, false, Minecraft.ON_OSX);
                else source.target.resize(targetWidth, targetHeight, Minecraft.ON_OSX);
                source.target.setFilterMode(GL11.GL_LINEAR);
                Diagnostics.debug("[ConsoleGlass] Capturing {} x {} to {} x {}", width, height, targetWidth, targetHeight);
            }
            // A shader pack can composite into a different FBO. Read the target the GUI actually draws into.
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, draw);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, source.target.frameBufferId);
            GL30.glBlitFramebuffer(viewport[0], viewport[1], viewport[0] + width, viewport[1] + height,
                    0, 0, targetWidth, targetHeight, GL11.GL_COLOR_BUFFER_BIT, multisampled ? GL11.GL_NEAREST : GL11.GL_LINEAR);
            source.filter(resized);
            source.captured = frame;
        } catch (RuntimeException error) {
            source.failed = true;
            Diagnostics.warn("[ConsoleGlass] Scene capture unavailable; using shaded panels", error);
        } finally {
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, read);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, draw);
            RenderSystem.viewport(viewport[0], viewport[1], width, height);
            if (scissor) GlStateManager._enableScissorTest();
        }
    }

    public static void panel(GuiGraphics graphics, float x, float y, float width, float height,
                             float radius, int accent, float emphasis) {
        panelOpacity(graphics,x,y,width,height,radius,accent,emphasis,1);
    }

    public static void panelOpacity(GuiGraphics graphics, float x, float y, float width, float height,
                                    float radius, int accent, float emphasis, float opacity) {
        if(!ConsoleAppearance.glass())return;
        // A button on an open sheet must not punch a window through to the world.
        Backdrop source = console.captured == frame ? console : scene;
        draw(graphics,x,y,width,height,radius,accent,emphasis,Math.min(1,opacity),source,true);
    }

    static void body(GuiGraphics graphics, float x, float y, float width, float height, float radius, int accent) {
        draw(graphics,x,y,width,height,radius,accent,0,1,scene,false);
    }

    public static void popup(GuiGraphics graphics, float x, float y, float width, float height,
                             float radius, int accent, float emphasis) {
        if(!ConsoleAppearance.glass())return;
        capture(graphics, console);
        draw(graphics, x, y, width, height, radius, accent, emphasis, 1, console,false);
    }

    private static void draw(GuiGraphics graphics, float x, float y, float width, float height,
                             float radius, int accent, float emphasis, float opacity, Backdrop source, boolean control) {
        if (width <= 0 || height <= 0 || opacity<=0) return;
        if (material == null || source.captured != frame || source.target == null || source.failed) {
            if (control) {
                GlassControls.surface(graphics,x,y,width,height,radius,
                        (int)(180*opacity)<<24 | 0xbadce7, (int)(215*opacity)<<24 | 0x4d666e,
                        (int)(220*opacity)<<24 | 0x25353e);
                return;
            }
            int left = Math.round(x), top = Math.round(y);
            graphics.fill(left, top, Math.round(x + width), Math.round(y + height), Math.round(226*opacity)<<24 | 0x1b2830);
            graphics.renderOutline(left, top, Math.round(width), Math.round(height), Math.round(153*opacity)<<24 | 0x5f7f88);
            return;
        }
        graphics.flush();
        var previousShader = RenderSystem.getShader();
        int previousTexture = RenderSystem.getShaderTexture(0);
        // Ending the GUI batch can disable blending while the shader blend-mode cache still
        // remembers the same blend factors. Explicitly enable it for the antialiased lens and fade.
        boolean wasBlending = GL11.glIsEnabled(GL11.GL_BLEND);
        try {
            var matrix = graphics.pose().last().pose();
            var mc = Minecraft.getInstance();
            var window = mc.getWindow();
            int[] viewport = source.viewport;
            float pointerX = (float) (mc.mouseHandler.xpos() / Math.max(1, window.getScreenWidth()));
            float pointerY = (float) (1 - mc.mouseHandler.ypos() / Math.max(1, window.getScreenHeight()));
            material.safeGetUniform("Surface").set(pointerX, pointerY, source == console ? 1f : 0f, control ? 1f : 0f);
            material.safeGetUniform("Lens").set(width, height, Math.max(1F, radius), Math.max(0F, Math.min(emphasis, 1F)));
            material.safeGetUniform("Opacity").set(opacity);
            material.safeGetUniform("View").set((float) viewport[0], (float) viewport[1], (float) viewport[2], (float) viewport[3]);
            material.safeGetUniform("Pigment").set(((accent >> 16) & 255) / 255F, ((accent >> 8) & 255) / 255F,
                    (accent & 255) / 255F, ConsoleAppearance.strong() ? 1F : 0F);
            RenderSystem.setShader(() -> material);
            RenderSystem.setShaderTexture(0, source.target.getColorTextureId());
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            var quad = Tesselator.getInstance().getBuilder();
            quad.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
            // Paint the contact shadow in the same draw. UV 0..1 still describes the exact hit rectangle.
            float pad = control ? 2f : 9f;
            float u = pad / width, v = pad / height;
            quad.vertex(matrix, x - pad, y - pad, 0).uv(-u, -v).endVertex();
            quad.vertex(matrix, x - pad, y + height + pad, 0).uv(-u, 1 + v).endVertex();
            quad.vertex(matrix, x + width + pad, y + height + pad, 0).uv(1 + u, 1 + v).endVertex();
            quad.vertex(matrix, x + width + pad, y - pad, 0).uv(1 + u, -v).endVertex();
            BufferUploader.drawWithShader(quad.end());
        } finally {
            if (!wasBlending) RenderSystem.disableBlend();
            RenderSystem.setShaderTexture(0, previousTexture);
            RenderSystem.setShader(() -> previousShader);
        }
    }
}
