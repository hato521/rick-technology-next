package cn.zzydd.mcmod.rick_technology.client.render;

import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import cn.zzydd.mcmod.rick_technology.client.ShaderPackState;
import cn.zzydd.mcmod.rick_technology.client.screen.GearPreferences;
import cn.zzydd.mcmod.rick_technology.portal.PortalStyle;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

import java.util.BitSet;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Prepare the animated albedo before the world pass. Only the pack's ordinary entity material
 * writes to its scene buffers, including in its shadow pass. Both ends can sample the same paint. */
@Mod.EventBusSubscriber(modid = RickPortalTechnology.MOD_ID, value = Dist.CLIENT)
public final class PortalFaceTexture {
    private record Face(PortalStyle style, PortalRenderer.Paint paint) {}
    private static final Map<Face, Slot> visible = new HashMap<>();
    record Layers(RenderType paint, RenderType emission) {}
    private static final EnumMap<PortalStyle,Layers> firstFrame = new EnumMap<>(PortalStyle.class);
    private static final BitSet slots = new BitSet();
    private static final Matrix4f IDENTITY = new Matrix4f();
    private static VertexBuffer quad;
    // Retain at most one unused colour/emission pair per resolution across all paints.
    // The three RGBA8 pairs together cost 2.625 MiB. They never own a material ID.
    private static final Spare[] spares = new Spare[3];
    private static final long IDLE_NANOS = 8_000_000_000L;
    private static int lastQuality = -1;
    private static boolean reloaded;

    private record Spare(TextureTarget colour, TextureTarget glow, long parked) {
        void destroy() {
            colour.destroyBuffers();
            if (glow != null) glow.destroyBuffers();
        }
    }

    private static int bucket(int size) {
        return size == 128 ? 0 : size == 256 ? 1 : 2;
    }

    private static void expire(long now, boolean all) {
        for (int i = 0; i < spares.length; i++) {
            var spare = spares[i];
            if (spare != null && (all || now - spare.parked >= IDLE_NANOS)) {
                spares[i] = null;
                spare.destroy();
            }
        }
    }

    private PortalFaceTexture() {}

    static Layers request(PortalStyle style, PortalRenderer.Paint paint, double distanceSquared, float radius) {
        Slot slot = visible.computeIfAbsent(new Face(style, paint), key -> new Slot());
        double pixels = Minecraft.getInstance().getWindow().getHeight() * radius / Math.sqrt(Math.max(1, distanceSquared));
        int size = pixels > 240 ? 512 : pixels > 110 ? 256 : 128;
        slot.requestedSize = Math.max(slot.requestedSize, size);
        if (slot.target != null) return slot.glow == null ? slot.plain : slot.enhanced;
        // Turning towards an already open door can precede the first offscreen paint by one frame.
        return firstFrame.computeIfAbsent(style, color -> new Layers(RenderType.entityCutoutNoCull(RickPortalTechnology.id(
                "textures/item/" + color.name().toLowerCase(Locale.ROOT) + "_portal_icon.png")), null));
    }

    @SubscribeEvent
    public static void prepare(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.START || visible.isEmpty()) return;
        var mc = Minecraft.getInstance();
        boolean active = mc.level != null && ShaderPackState.active();
        int read = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int draw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int[] viewport = new int[4];
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
        int texture = RenderSystem.getShaderTexture(0);
        boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
        try {
            // Destroying a TextureTarget also unbinds the framebuffer, even on a cleanup-only frame.
            visible.values().removeIf(slot -> {
                if (active && slot.requestedSize > 0) return false;
                slot.release();
                return true;
            });
            long now = System.nanoTime();
            int quality = GearPreferences.quality();
            boolean reset = reloaded;
            reloaded = false;
            expire(now, visible.isEmpty() || reset || quality != lastQuality);
            lastQuality = quality;
            if (visible.isEmpty()) {
                if (quad != null) quad.close();
                quad = null;
                return;
            }
            if (scissor) RenderSystem.disableScissor();
            RenderSystem.setShaderTexture(0, PortalRenderer.TEXTURE);
            visible.forEach((face, slot) -> {
                var program = PortalRenderer.shaderForDraw(face.style, face.paint);
                if (program != null) {
                    slot.bindTarget(quality >= 2, now, reset);
                    if (quad == null) quad = createQuad();
                    quad.bind();
                    quad.drawWithShader(IDENTITY, IDENTITY, program);
                }
                slot.requestedSize = 0;
            });
        } finally {
            VertexBuffer.unbind();
            RenderSystem.setShaderTexture(0, texture);
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, read);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, draw);
            RenderSystem.viewport(viewport[0], viewport[1], viewport[2], viewport[3]);
            if (scissor) com.mojang.blaze3d.platform.GlStateManager._enableScissorTest();
        }
    }

    private static VertexBuffer createQuad() {
        var mesh = new BufferBuilder(128);
        mesh.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL);
        for (int i = 0; i < 4; i++) {
            int u = (i == 1 || i == 2) ? 1 : 0;
            int v = i >= 2 ? 1 : 0;
            mesh.vertex(2*u-1,2*v-1,0).uv(u,v).color(0,0,0,128).normal(0,0,1).endVertex();
        }
        var buffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
        buffer.bind();
        buffer.upload(mesh.end());
        return buffer;
    }

    private static final class Slot extends AbstractTexture {
        private final int index = slots.nextClearBit(0);
        private final ResourceLocation id = RickPortalTechnology.id("dynamic/portal_face_" + index);
        private final ResourceLocation glowId = RickPortalTechnology.id("dynamic/portal_emission_" + index);
        private final Layers plain = new Layers(RenderType.entityCutoutNoCull(id), null);
        private final Layers enhanced = new Layers(plain.paint(), PortalRenderer.emission(glowId));
        private final AbstractTexture glowView = new AbstractTexture() {
            @Override public int getId() { return glow.getColorTextureId(); }
            @Override public void load(ResourceManager resources) {}
            @Override public void setFilter(boolean blur, boolean mipmap) {}
        };
        private TextureTarget glow;
        private TextureTarget target;
        private int requestedSize;
        private boolean registered;

        Slot() { slots.set(index); }

        void bindTarget(boolean enhanced, long now, boolean reset) {
            boolean first = target == null;
            boolean hadGlow = glow != null;
            if (first || reset || target.width != requestedSize) {
                int next = bucket(requestedSize);
                var spare = spares[next];
                spares[next] = null;
                TextureTarget replacement;
                if (spare == null) {
                    replacement = new TextureTarget(requestedSize, requestedSize, false, Minecraft.ON_OSX);
                    replacement.setClearColor(0,0,0,0);
                    replacement.setFilterMode(GL11.GL_LINEAR);
                } else replacement = spare.colour;
                // Only put the old target in the pool after a replacement exists. A failed
                // allocation must never leave a live slot sharing storage with a spare.
                if (!first) {
                    int old = bucket(target.width);
                    if (!reset && enhanced == hadGlow && spares[old] == null)
                        spares[old] = new Spare(target, glow, now);
                    else destroyTargets();
                }
                target = replacement;
                glow = spare == null ? null : spare.glow;
                if (first) Minecraft.getInstance().getTextureManager().register(id, this);
            }
            // Change the second attachment before painting, so a live quality switch keeps the same base texture.
            if (enhanced) {
                if (glow == null) {
                    glow = new TextureTarget(requestedSize, requestedSize, false, Minecraft.ON_OSX);
                    attachGlow();
                }
                if (!hadGlow) Minecraft.getInstance().getTextureManager().register(glowId, glowView);
            } else if (hadGlow) {
                if (glow != null) {
                    target.bindWrite(false);
                    GL20.glDrawBuffers(GL30.GL_COLOR_ATTACHMENT0);
                    GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT1, GL11.GL_TEXTURE_2D, 0, 0);
                    glow.destroyBuffers();
                    glow = null;
                }
                Minecraft.getInstance().getTextureManager().release(glowId);
            }
            // Discarded fragments must never expose another palette, even after a size switch.
            target.clear(Minecraft.ON_OSX);
            target.bindWrite(true);
        }

        private void attachGlow() {
            // Share the paint evaluation, UVs and alpha edge for the lifetime of this pair.
            glow.setFilterMode(GL11.GL_LINEAR);
            target.bindWrite(false);
            GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT1, GL11.GL_TEXTURE_2D,
                    glow.getColorTextureId(), 0);
            GL20.glDrawBuffers(new int[]{GL30.GL_COLOR_ATTACHMENT0, GL30.GL_COLOR_ATTACHMENT1});
        }

        void release() {
            if (target != null) {
                var textures = Minecraft.getInstance().getTextureManager();
                registered = false;
                if (glow != null) textures.release(glowId);
                textures.release(id);
                close();
            }
            slots.clear(index);
        }

        // The framebuffer owns both the GL texture and its linear filter.
        @Override public int getId() { return target.getColorTextureId(); }
        @Override public void load(ResourceManager resources) {
            // TextureManager re-registers the same view on reload. Retire old targets at
            // the start of the next render tick, where framebuffer restores are scoped.
            if (registered) reloaded = true;
            registered = true;
        }
        @Override public void setFilter(boolean blur, boolean mipmap) {}
        @Override public void close() {
            // TextureManager shutdown can be the last callback, without a following render tick.
            if (registered) expire(0, true);
            destroyTargets();
        }
        private void destroyTargets() {
            if (target != null) target.destroyBuffers();
            if (glow != null) glow.destroyBuffers();
            target = null;
            glow = null;
        }
    }
}
