package cn.zzydd.mcmod.rick_technology.client.render;

import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import cn.zzydd.mcmod.rick_technology.Diagnostics;
import cn.zzydd.mcmod.rick_technology.client.PortalTransitClient;
import cn.zzydd.mcmod.rick_technology.client.ShaderPackState;
import cn.zzydd.mcmod.rick_technology.portal.PortalEntity;
import cn.zzydd.mcmod.rick_technology.portal.PortalFootprint;
import cn.zzydd.mcmod.rick_technology.portal.PortalStyle;
import com.mojang.blaze3d.shaders.AbstractUniform;
import com.mojang.blaze3d.vertex.*;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterShadersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.opengl.GL11;

import java.io.IOException;
import cn.zzydd.mcmod.rick_technology.network.FacePalette;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import cn.zzydd.mcmod.rick_technology.client.screen.GearPreferences;
import cn.zzydd.mcmod.rick_technology.portal.PortalShotSettings;

@Mod.EventBusSubscriber(modid=RickPortalTechnology.MOD_ID, bus=Mod.EventBusSubscriber.Bus.MOD, value=Dist.CLIENT)
public final class PortalRenderer extends EntityRenderer<PortalEntity> {
    static final ResourceLocation TEXTURE = RickPortalTechnology.id("textures/entity/portal_vortex.png");
    private static final ResourceLocation PIXELS = RickPortalTechnology.id("textures/entity/portal_pixels.png");
    private static final FacePalette PIXEL_BLUE = new FacePalette(0x1b53ae, 0x6bc8f7, 0xddfaff);
    private static final FacePalette PIXEL_GREEN = new FacePalette(0x429203, 0x91df38, 0xf7ffda);
    private static final FacePalette PIXEL_YELLOW = new FacePalette(0xb27509, 0xffdb47, 0xfff7d4);
    private static ShaderInstance pixelShader;
    private static FaceProgram original, interior;
    private static boolean innerWithHighlights;

    // Locations are program-local. A live quality switch changes neither the material
    // cache key nor the shot clock and must never write into the previous program.
    private record FaceProgram(ShaderInstance shader, AbstractUniform detail, AbstractUniform style,
                               AbstractUniform spinTurns, AbstractUniform waveAngles, AbstractUniform rimPhase,
                               AbstractUniform strokePhase, AbstractUniform strokeCycle) {
        FaceProgram(ShaderInstance shader) {
            this(shader, shader.safeGetUniform("Detail"), shader.safeGetUniform("Style"),
                    shader.safeGetUniform("SpinTurns"), shader.safeGetUniform("WaveAngles"),
                    shader.safeGetUniform("RimPhase"), shader.safeGetUniform("StrokePhase"),
                    shader.safeGetUniform("StrokeCycle"));
        }
    }
    private final PortalMembrane.EntityLayers entityLayers = new PortalMembrane.EntityLayers();
    record Paint(FacePalette palette, float speed, int variation, int seed) {
        private static final Paint AUTO = new Paint(FacePalette.AUTO, 1, 1, 0);
        static Paint from(PortalShotSettings shot) {
            return shot == null ? AUTO : new Paint(shot.palette(), shot.speed(), shot.variation(), shot.seed());
        }
    }
    private record Face(PortalStyle style, Paint paint) {}
    private static final EnumMap<PortalStyle,RenderType> DEFAULTS = new EnumMap<>(PortalStyle.class);
    private static final LinkedHashMap<Face,RenderType> CUSTOM = new LinkedHashMap<>(16,.75f,true);
    // Bind style and palette at flush time. Both the world and preview may draw
    // several colors or owners using the same shader in one frame.
    private static RenderType face(PortalStyle style, Paint paint) {
        if (paint == Paint.AUTO) return DEFAULTS.computeIfAbsent(style, color -> Shards.type(color, Paint.AUTO));
        var face = new Face(style, paint);
        var batch = CUSTOM.get(face);
        if (batch == null) {
            if (CUSTOM.size() >= 64) CUSTOM.remove(CUSTOM.keySet().iterator().next());
            batch = Shards.type(style, paint);
            CUSTOM.put(face,batch);
        }
        return batch;
    }
    /** Draw an unsaved style with the real face shader and the observer's local quality. */
    public static void preview(GuiGraphics gui, int x, int y, int radius, PortalGunTier tier, FacePalette palette,
                               float speed, int variation, boolean randomStart) {
        var player = Minecraft.getInstance().player;
        if (player == null || radius <= 0 || !faceReady()) return;
        int seed = player.getUUID().hashCode();
        if (randomStart) seed = Integer.rotateLeft(seed, 13) ^ 0x3e914dc5;
        var material = face(PortalStyle.fromTier(tier), new Paint(palette, speed, variation, seed));
        gui.flush();
        var pose = gui.pose();
        pose.pushPose();
        try {
            pose.translate(x, y, 0);
            pose.scale(1, -1, 1);
            PortalMembrane.draw(gui.bufferSource().getBuffer(material), pose.last(), radius, null);
            gui.bufferSource().endBatch(material);
        } finally {
            pose.popPose();
        }
    }

    private static void tint(ShaderInstance shader,String name,int rgb) {
        var u = shader.safeGetUniform(name);
        if (rgb < 0) u.set(-1f,-1f,-1f);
        else u.set((rgb>>16)/255f,(rgb>>8&255)/255f,(rgb&255)/255f);
    }
    // Front-view rates measured in the fully open sections of the approved oblique reference.
    private static final double TAU = 2 * Math.PI;
    // portal_face.fsh advances every time-varying simplex lattice by an integer shift per block.
    private static final double NOISE_BLOCK_SECONDS = 600;

    @SubscribeEvent
    public static void loadShader(RegisterShadersEvent event) throws IOException {
        PortalFxGeometry.registerArcShader(event);
        event.registerShader(new ShaderInstance(event.getResourceProvider(), "rick_technology:portal_pixels",
                DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL), program -> {
            pixelShader = program;
            Minecraft.getInstance().getTextureManager().getTexture(PIXELS);
            Diagnostics.debug("PORTAL_PIXEL_READY frames=64 grid=48");
        });
        event.registerShader(new ShaderInstance(event.getResourceProvider(), "rick_technology:portal_face",
                DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL), program -> {
            original = new FaceProgram(program);
            // Decode and upload the material with client resources, before the
            // first visible portal frame has to fit into a short opening budget.
            Minecraft.getInstance().getTextureManager().getTexture(TEXTURE);
            Diagnostics.debug("PORTAL_MEMBRANE_SHADER_READY");
            Diagnostics.debug("PORTAL_REALTIME_SURFACE_READY");
            Diagnostics.debug("PORTAL_EMISSION_BRUSH_READY");
        });
        event.registerShader(new ShaderInstance(event.getResourceProvider(), "rick_technology:portal_face_inner",
                DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL), program -> {
            interior = new FaceProgram(program);
            // Mesa/Zink changed derivatives at the .804 paint join even when the skipped
            // work was well inside it. Only opt in the verified native compiler for those
            // two tiers. Low never evaluates that join.
            innerWithHighlights = "NVIDIA Corporation".equals(GL11.glGetString(GL11.GL_VENDOR));
            Diagnostics.debug("PORTAL_INNER_SHADER_READY highlights={}", innerWithHighlights);
        });
    }

    public PortalRenderer(EntityRendererProvider.Context context) {
        super(context);
        shadowRadius = 0;
        shadowStrength = 0;
    }

    @Override
    public void render(PortalEntity portal, float yaw, float partial, PoseStack poses,
                       MultiBufferSource buffers, int light) {
        PortalStyle style = portal.style();
        boolean opening = portal.presentationOpening() && portal.openingAccents();
        boolean closing = portal.presentationClosing();
        float progress = portal.presentationProgress(partial);
        if (closing) {
            float from = portal.interruptedOpeningProgress();
            if (from < 1F) {
                // The same forward curve and accents run backwards from the interrupted pose.
                progress = from * (1F - progress);
                opening = portal.openingAccents();
                closing = false;
            }
        }
        float scale = portal.visualScale(partial);
        if (scale <= 0 && !(opening || closing)) return;
        if (!faceReady()) return;
        float radius = PortalFootprint.QUAD_RADIUS * scale;
        poses.pushPose();
        try {
            var offset = portal.apertureCenter(partial).subtract(portal.position());
            poses.translate(offset.x, offset.y, offset.z);
            orient(poses, portal.normal());
            var matrix = poses.last().pose();
            var paint = Paint.from(portal.shotSettings());
            if (ShaderPackState.active()) {
                var camera = entityRenderDispatcher.camera.getPosition();
                // Opening starts at zero radius. Prepare its paint ahead of the first visible frame.
                var material = PortalFaceTexture.request(style, paint, portal.distanceToSqr(camera), radius);
                if (radius > 0) {
                    var membrane = PortalTransitClient.membrane(portal.getUUID(), partial);
                    entityLayers.draw(buffers,material,poses.last(),radius,membrane,portal,camera,partial);
                }
            } else if (radius > 0) {
                var membrane = PortalTransitClient.membrane(portal.getUUID(), partial);
                PortalMembrane.drawNative(buffers.getBuffer(face(style, paint)), poses.last(), radius, membrane,
                        portal,entityRenderDispatcher.camera.getPosition(),partial);
            }
            boolean collapsedAccent = closing && portal.closingAccents();
            if ((opening || collapsedAccent) && GearPreferences.quality() > 0) {
                PortalFaceAccents.render(portal, matrix, buffers, progress, opening, collapsedAccent, radius);
            }
        } finally {
            poses.popPose();
        }
        super.render(portal, yaw, partial, poses, buffers, light);
    }

    // Do not enqueue a draw during loading if its own material is unavailable.
    private static boolean faceReady() {
        return GearPreferences.quality() == 0 ? pixelShader != null : original != null;
    }

    private static ShaderInstance pixelFace(PortalStyle style, FacePalette colors, double seconds, double pattern) {
        // Each mask has its own automatic pigment. A custom color overrides only that layer.
        var defaults = switch (style) {
            case BLUE -> PIXEL_BLUE;
            case GREEN -> PIXEL_GREEN;
            case YELLOW -> PIXEL_YELLOW;
        };
        var shader = pixelShader;
        tint(shader, "BaseColor", colors.base() < 0 ? defaults.base() : colors.base());
        tint(shader, "SurfaceColor", colors.surface() < 0 ? defaults.surface() : colors.surface());
        tint(shader, "HighlightColor", colors.highlight() < 0 ? defaults.highlight() : colors.highlight());
        // The 8×8 atlas contains a periodic deformation. Only the tile wraps every four
        // pattern seconds. Spin keeps its own continuous clock, including at frame 63 → 0.
        double angle = TAU * turn(seconds, 360 / 11.5);
        int frame = (int) ((pattern % 4.0) * 16.0);
        shader.safeGetUniform("Tile").set((float) Math.cos(angle), (float) Math.sin(angle),
                ((frame & 7) + .5f) / 8, ((frame >> 3) + .5f) / 8);
        shader.setSampler("PixelAtlas", Minecraft.getInstance().getTextureManager().getTexture(PIXELS));
        return shader;
    }

    static ShaderInstance shaderForDraw(PortalStyle style, Paint paint) {
        // Use interpolated world time so a later observer sees the same pair of rotating faces.
        int quality = GearPreferences.quality();
        var minecraft = Minecraft.getInstance();
        double clock = (minecraft.level.getGameTime() + (double)minecraft.getFrameTime()) * .05
                + Integer.toUnsignedLong(paint.seed()) / 4294967296.0 * 130.0;
        double seconds = clock * paint.speed();
        double patternClock = clock * (paint.variation() == 0 ? .5 : paint.variation() == 2 ? 1.65 : 1.0);
        // The offscreen path also selects at flush time. Only low through high use Detail.
        if (quality == 0) {
            return pixelShader == null ? null : pixelFace(style, paint.palette(), seconds, patternClock);
        }

        var program = interior != null && (quality == 1 || innerWithHighlights) ? interior : original;
        if (program == null) return null;
        var shader = program.shader;
        program.style.set(style.ordinal());
        var palette = paint.palette();
        tint(shader,"BaseColor",palette.base());
        tint(shader,"SurfaceColor",palette.surface());
        tint(shader,"HighlightColor",palette.highlight());
        program.detail.set(quality);
        // Subtracting full world-age rotations from a pixel angle quantizes the rim in old saves.
        program.spinTurns.set(turn(seconds, 360 / 15.5), turn(seconds, 360 / 11.5), turn(seconds, 360 / 18.25));
        program.rimPhase.set(turn(patternClock, 1 / .211));
        program.waveAngles.set(angle(patternClock, .065), angle(patternClock, .64),
                angle(patternClock, .55), angle(patternClock, .14));

        // Keep event identities as low integer bits for the shader hash, and interpolate only local age.
        double innerAge = patternClock / 11.8, rimAge = patternClock / 10.4;
        long inner = (long)innerAge, rim = (long)rimAge;
        program.strokePhase.set((float)(innerAge - inner), (float)(rimAge - rim),
                (float)(patternClock % NOISE_BLOCK_SECONDS), turn(patternClock, 10000));
        program.strokeCycle.set((int)inner, (int)rim, (int)(long)(patternClock / NOISE_BLOCK_SECONDS));
        return shader;
    }

    private static float turn(double seconds, double period) {
        // Reduce each clock before converting to a float so long sessions keep sub-frame precision.
        return (float)((seconds % period) / period);
    }

    private static float angle(double seconds, double radiansPerSecond) {
        return (float)((seconds % (TAU / radiansPerSecond)) * radiansPerSecond);
    }

    static void orient(PoseStack poses, Direction normal) {
        switch (normal) {
            case NORTH -> poses.mulPose(Axis.YP.rotationDegrees(180));
            case EAST -> poses.mulPose(Axis.YP.rotationDegrees(90));
            case WEST -> poses.mulPose(Axis.YP.rotationDegrees(-90));
            case UP -> poses.mulPose(Axis.XP.rotationDegrees(-90));
            case DOWN -> poses.mulPose(Axis.XP.rotationDegrees(90));
            case SOUTH -> { }
        }
    }

    @Override public ResourceLocation getTextureLocation(PortalEntity portal) { return TEXTURE; }

    static RenderType emission(ResourceLocation texture) { return Shards.emission(texture); }

    private static final class Shards extends RenderStateShard {
        private Shards() { super("portal_face", () -> {}, () -> {}); }
        static RenderType emission(ResourceLocation texture) {
            // Both sides use Minecraft's eyes shader and the already drawn membrane depth.
            return RenderType.create("rick_technology_portal_emission", DefaultVertexFormat.NEW_ENTITY,
                    VertexFormat.Mode.QUADS, 256, false, false, RenderType.CompositeState.builder()
                    .setShaderState(RENDERTYPE_EYES_SHADER).setTextureState(new TextureStateShard(texture,false,false))
                    .setCullState(NO_CULL).setTransparencyState(ADDITIVE_TRANSPARENCY)
                    .setDepthTestState(EQUAL_DEPTH_TEST).setWriteMaskState(COLOR_WRITE).createCompositeState(false));
        }
        static RenderType type(PortalStyle style, Paint paint) {
            return RenderType.create("rick_technology_portal_face", DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL,
                    VertexFormat.Mode.QUADS, 256, false, false, RenderType.CompositeState.builder()
                    .setShaderState(new ShaderStateShard(() -> shaderForDraw(style, paint)))
                    .setTextureState(new TextureStateShard(TEXTURE, true, false))
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY).setCullState(NO_CULL)
                    .setDepthTestState(LEQUAL_DEPTH_TEST).setWriteMaskState(COLOR_DEPTH_WRITE)
                    .createCompositeState(false));
        }
    }
}
