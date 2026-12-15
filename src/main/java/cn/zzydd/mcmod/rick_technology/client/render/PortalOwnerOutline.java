package cn.zzydd.mcmod.rick_technology.client.render;

import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import cn.zzydd.mcmod.rick_technology.client.OwnedPortalSelection;
import cn.zzydd.mcmod.rick_technology.config.PortalVisualConfig;
import cn.zzydd.mcmod.rick_technology.portal.PortalEntity;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;

/** A private line pass. No entity glow flags or world occlusion state are changed. */
@Mod.EventBusSubscriber(modid = RickPortalTechnology.MOD_ID, value = Dist.CLIENT)
public final class PortalOwnerOutline extends RenderStateShard {
    private static final int STEPS = 64;
    private static final float[] X = new float[STEPS], Y = new float[STEPS];
    private static final RenderType LINE = RenderType.create("rick_technology_portal_owner_outline",
            DefaultVertexFormat.POSITION_COLOR, VertexFormat.Mode.QUADS, 256, false, false,
            RenderType.CompositeState.builder().setShaderState(POSITION_COLOR_SHADER)
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY).setCullState(NO_CULL)
                    .setDepthTestState(NO_DEPTH_TEST).setWriteMaskState(COLOR_WRITE).createCompositeState(false));
    static {
        for (int i = 0; i < STEPS; ++i) {
            double angle = i * (2 * Math.PI / STEPS);
            X[i] = (float)Math.cos(angle);
            Y[i] = (float)Math.sin(angle);
        }
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL
                || PortalVisualConfig.outlineMode() == PortalVisualConfig.OutlineMode.OFF) return;
        var mc = Minecraft.getInstance();
        var level = mc.level;
        if (level == null || mc.player == null) return;
        var pairs = OwnedPortalSelection.outlined(level);
        if (pairs.isEmpty()) return;

        long now = level.getGameTime();
        var dimension = level.dimension().location();
        var eye = event.getCamera().getPosition();
        var poses = new PoseStack();
        if (!OwnedPortalSelection.applyView(level, poses)) return;
        var buffers = mc.renderBuffers().bufferSource();
        float pixel = 2 / (Math.max(1, mc.getWindow().getHeight()) * event.getProjectionMatrix().m11());
        VertexConsumer out = null;
        for (var pair : pairs) {
            if (!OwnedPortalSelection.live(pair, now)) continue;
            for (var endpoint : pair.endpoints()) {
                if (!endpoint.dimension().equals(dimension)) continue;
                var portal = OwnedPortalSelection.tracked(level, endpoint);
                if (portal == null || portal.phase() == PortalEntity.PHASE_CLOSING
                        || !event.getFrustum().isVisible(portal.getBoundingBoxForCulling())) continue;
                float radius = OwnedPortalSelection.FACE_RADIUS * portal.visualScale(event.getPartialTick());
                if (radius < .02F) continue;
                if (out == null) out = buffers.getBuffer(LINE);
                var delta = endpoint.center().subtract(eye);
                poses.pushPose();
                try {
                    poses.translate(delta.x, delta.y, delta.z);
                    PortalRenderer.orient(poses, portal.normal());
                    float halfWidth = Math.min(radius * .06F, Math.max(.006F, (float)delta.length() * pixel));
                    var matrix = poses.last().pose();
                    ring(out, matrix, radius - halfWidth, radius + halfWidth, 0x121c1c, 190);
                    ring(out, matrix, radius - halfWidth * .55F, radius + halfWidth * .55F, pair.style().color(), 240);
                } finally {
                    poses.popPose();
                }
            }
        }
        if (out != null) {
            // The world or shader pack may leave depth enabled; restore that state after this batch.
            boolean depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
            RenderSystem.disableDepthTest();
            RenderSystem.backupProjectionMatrix();
            RenderSystem.setProjectionMatrix(event.getProjectionMatrix(), VertexSorting.DISTANCE_TO_ORIGIN);
            var modelView = RenderSystem.getModelViewStack();
            modelView.pushPose();
            modelView.setIdentity();
            RenderSystem.applyModelViewMatrix();
            try {
                buffers.endBatch(LINE);
            } finally {
                modelView.popPose();
                RenderSystem.applyModelViewMatrix();
                RenderSystem.restoreProjectionMatrix();
                if (depth) RenderSystem.enableDepthTest();
            }
        }
    }

    private static void ring(VertexConsumer out, Matrix4f matrix, float inner, float outer, int color, int alpha) {
        for (int i = 0; i < STEPS; ++i) {
            int next = (i + 1) % STEPS;
            PortalFxGeometry.vertex(out, matrix, inner * X[i], inner * Y[i], 0, color, alpha);
            PortalFxGeometry.vertex(out, matrix, outer * X[i], outer * Y[i], 0, color, alpha);
            PortalFxGeometry.vertex(out, matrix, outer * X[next], outer * Y[next], 0, color, alpha);
            PortalFxGeometry.vertex(out, matrix, inner * X[next], inner * Y[next], 0, color, alpha);
        }
    }

    private PortalOwnerOutline() { super("portal_owner_outline", () -> {}, () -> {}); }
}
