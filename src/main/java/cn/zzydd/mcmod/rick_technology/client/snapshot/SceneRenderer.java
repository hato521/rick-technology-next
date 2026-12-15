package cn.zzydd.mcmod.rick_technology.client.snapshot;

import cn.zzydd.mcmod.rick_technology.entity.PortalPeekHead;
import cn.zzydd.mcmod.rick_technology.mixin.PeekLevelRendererAccess;
import cn.zzydd.mcmod.rick_technology.mixin.SnapshotLevelAccess;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.mojang.math.Axis;
import net.minecraft.client.Camera;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.fml.ModList;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;

import static cn.zzydd.mcmod.rick_technology.client.snapshot.SceneCapture.HEIGHT;
import static cn.zzydd.mcmod.rick_technology.client.snapshot.SceneCapture.WIDTH;

/** A small independent color/depth target. Never replace the main render target or the player's
 * camera, and never draw portals, particle batches, overlays, hands or screen contents here. */
final class SceneRenderer extends Camera {
    static final boolean SODIUM = ModList.get().isLoaded("embeddium") || ModList.get().isLoaded("rubidium");
    private final Minecraft mc;
    private final SnapshotLevelAccess layers;
    private final float partial;
    private final Vec3 eye;
    private final PoseStack pose = new PoseStack();
    private final Matrix4f projection;
    private final Frustum frustum;

    private SceneRenderer(Minecraft mc, SceneCapture.View view, float partial) {
        this.mc = mc;
        this.layers = (SnapshotLevelAccess)mc.levelRenderer;
        this.partial = partial;
        this.eye = view.eye();
        setup(mc.level, mc.player, false, false, partial);
        setPosition(eye);
        setRotation(view.yaw(), view.pitch());
        pose.mulPose(Axis.XP.rotationDegrees(getXRot()));
        pose.mulPose(Axis.YP.rotationDegrees(getYRot() + 180));
        projection = new Matrix4f().perspective((float)Math.toRadians(view.fov()), (float)WIDTH / HEIGHT,
                .05F, Math.max(256, mc.gameRenderer.getRenderDistance() * 4));
        frustum = new Frustum(pose.last().pose(), projection);
        frustum.prepare(eye.x, eye.y, eye.z);
    }

    static SceneReadback draw(Minecraft mc, SceneCapture.View view, float partial, SceneTerrain terrain) {
        var photo = new SceneRenderer(mc, view, partial);
        if (SODIUM) {
            if (!terrain.ready(mc, photo, null)) {
                // The entrance looks back at the player. Sections behind the main camera
                // may never enter Embeddium's build queue if we only poll isChunkCompiled.
                if (terrain.requestVisibilityPass()) photo.setupTerrain();
                return null;
            }
            return photo.draw();
        }
        // applyFrustum filters the asynchronously rebuilt visibility graph. Verify this very list
        // before touching an FBO. Restoring it matters even on a deferred shot if the main camera
        // has not moved enough for vanilla to update its frustum on the following world draw.
        var visible = photo.layers.rick$photoVisible();
        var before = visible.clone();
        try {
            photo.layers.rick$photoCull(new Frustum(photo.frustum).offsetToFullyIncludeCameraCube(8));
            if (!terrain.ready(mc, photo, visible)) return null;
            return photo.draw();
        } finally {
            visible.clear();
            visible.addAll(before);
        }
    }

    private SceneReadback draw() {
        var previousProjection = RenderSystem.getProjectionMatrix();
        var previousSorting = RenderSystem.getVertexSorting();
        var previousRotation = RenderSystem.getInverseViewRotationMatrix();
        var previousShader = RenderSystem.getShader();
        var previousColor = RenderSystem.getShaderColor().clone();
        int[] textures = {RenderSystem.getShaderTexture(0), RenderSystem.getShaderTexture(1), RenderSystem.getShaderTexture(2)};
        var model = RenderSystem.getModelViewStack();
        model.pushPose();
        try {
            var frame = SceneReadback.target();
            frame.bindWrite(true);
            model.setIdentity();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(projection, VertexSorting.DISTANCE_TO_ORIGIN);
            RenderSystem.setInverseViewRotationMatrix(new Matrix3f(pose.last().normal()).invert());
            RenderSystem.setShaderColor(1, 1, 1, 1);
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);
            RenderSystem.enableCull();
            RenderSystem.disableBlend();
            landscape();
            return SceneReadback.read(frame);
        } finally {
            mc.getMainRenderTarget().bindWrite(true);
            model.popPose();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(previousProjection, previousSorting);
            RenderSystem.setInverseViewRotationMatrix(previousRotation);
            RenderSystem.setShader(() -> previousShader);
            for (int i = 0; i < textures.length; i++) RenderSystem.setShaderTexture(i, textures[i]);
            RenderSystem.setShaderColor(previousColor[0], previousColor[1], previousColor[2], previousColor[3]);
            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.depthMask(true);
            RenderSystem.enableDepthTest();
            RenderSystem.enableCull();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
        }
    }

    private void landscape() {
        var level = mc.level;
        var renderer = mc.levelRenderer;
        float distance = mc.gameRenderer.getRenderDistance();
        boolean fog = level.effects().isFoggyAt(getBlockPosition().getX(), getBlockPosition().getZ())
                || mc.gui.getBossOverlay().shouldCreateWorldFog();
        FogRenderer.setupColor(this, partial, level, mc.options.getEffectiveRenderDistance(),
                mc.gameRenderer.getDarkenWorldAmount(partial));
        FogRenderer.levelFogColor();
        RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT | GL11.GL_COLOR_BUFFER_BIT, Minecraft.ON_OSX);
        RenderSystem.setShader(GameRenderer::getPositionShader);
        renderer.renderSky(pose, projection, partial, this, fog,
                () -> FogRenderer.setupFog(this, FogRenderer.FogMode.FOG_SKY, distance, fog, partial));
        FogRenderer.setupFog(this, FogRenderer.FogMode.FOG_TERRAIN, Math.max(32, distance), fog, partial);

        // Embeddium replaces the vanilla visible list. Its next setupTerrain sees the normal camera.
        if (SODIUM) setupTerrain();
        layer(RenderType.solid());
        layer(RenderType.cutoutMipped());
        layer(RenderType.cutout());
        actors();
        layer(RenderType.translucent());
        layer(RenderType.tripwire());
        var model = RenderSystem.getModelViewStack();
        model.mulPoseMatrix(pose.last().pose());
        RenderSystem.applyModelViewMatrix();
        if (mc.options.getCloudsType() != CloudStatus.OFF) {
            RenderSystem.setShader(GameRenderer::getPositionTexColorNormalShader);
            renderer.renderClouds(pose, projection, partial, eye.x, eye.y, eye.z);
        }
        RenderSystem.depthMask(false);
        layers.rick$photoWeather(mc.gameRenderer.lightTexture(), partial, eye.x, eye.y, eye.z);
    }

    private void setupTerrain() {
        ((PeekLevelRendererAccess)mc.levelRenderer).rick$setupTerrain(this, frustum, false, mc.player.isSpectator());
    }

    private void layer(RenderType type) {
        layers.rick$photoLayer(type, pose, eye.x, eye.y, eye.z, projection);
    }

    private void actors() {
        var entities = mc.getEntityRenderDispatcher();
        var blocks = mc.getBlockEntityRenderDispatcher();
        if (mc.level.effects().constantAmbientLight()) Lighting.setupNetherLevel(pose.last().pose());
        else Lighting.setupLevel(pose.last().pose());
        entities.prepare(mc.level, this, null);
        blocks.prepare(mc.level, this, null);
        // A private batch keeps third-party entity layers from flushing the player's pending draw.
        var buffers = MultiBufferSource.immediate(new BufferBuilder(65536));
        for (var entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof LivingEntity) || entity instanceof Player || entity instanceof PortalPeekHead) continue;
            if (!entities.shouldRender(entity, frustum, eye.x, eye.y, eye.z)) continue;
            layers.rick$photoEntity(entity, eye.x, eye.y, eye.z, partial, pose, buffers);
        }
        // Include chests, signs and other animated blocks near the camera, using loaded chunks only.
        int cx = getBlockPosition().getX() >> 4, cz = getBlockPosition().getZ() >> 4;
        for (int x = cx - 2; x <= cx + 2; x++) for (int z = cz - 2; z <= cz + 2; z++) {
            var chunk = mc.level.getChunkSource().getChunkNow(x, z);
            if (chunk == null) continue;
            for (var block : chunk.getBlockEntities().values()) {
                BlockPos pos = block.getBlockPos();
                if (block.isRemoved() || !frustum.isVisible(new AABB(pos))) continue;
                pose.pushPose();
                try {
                    pose.translate(pos.getX() - eye.x, pos.getY() - eye.y, pos.getZ() - eye.z);
                    blocks.render(block, partial, pose, buffers);
                } finally {
                    pose.popPose();
                }
            }
        }
        buffers.endBatch();
        // The regular render immediately following the photo prepares both dispatchers again.
    }
}
