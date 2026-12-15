package cn.zzydd.mcmod.rick_technology.client.render;

import cn.zzydd.mcmod.rick_technology.Diagnostics;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RegisterShadersEvent;
import org.joml.Matrix4f;

import java.io.IOException;

/** Shared untextured, depth-tested sprites for the brief parts of a door animation. */
final class PortalFxGeometry extends RenderStateShard {
    private static ShaderInstance arcShader;
    static final RenderType ARC = RenderType.create("rick_technology_portal_arc",
            DefaultVertexFormat.POSITION_COLOR, VertexFormat.Mode.QUADS, 256, false, false,
            RenderType.CompositeState.builder().setShaderState(new ShaderStateShard(() -> arcShader))
                    // Keep the batch and portal_arc.json on ordinary transparency. An additive
                    // shader blend mode leaves the sky shader to overwrite the sky's own factors.
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY).setCullState(NO_CULL)
                    .setDepthTestState(LEQUAL_DEPTH_TEST).setWriteMaskState(COLOR_WRITE)
                    .setLayeringState(POLYGON_OFFSET_LAYERING).createCompositeState(false));

    static final RenderType TYPE = RenderType.create("rick_technology_portal_sparks",
            DefaultVertexFormat.POSITION_COLOR, VertexFormat.Mode.QUADS, 256, false, false,
            RenderType.CompositeState.builder().setShaderState(POSITION_COLOR_SHADER)
                    .setTransparencyState(ADDITIVE_TRANSPARENCY).setCullState(NO_CULL)
                    .setDepthTestState(LEQUAL_DEPTH_TEST).setWriteMaskState(COLOR_WRITE)
                    .setLayeringState(POLYGON_OFFSET_LAYERING).createCompositeState(false));

    private PortalFxGeometry() { super("portal_sparks", () -> {}, () -> {}); }

    static void registerArcShader(RegisterShadersEvent event) throws IOException {
        event.registerShader(new ShaderInstance(event.getResourceProvider(), "rick_technology:portal_arc",
                DefaultVertexFormat.POSITION_COLOR), program -> {
            arcShader = program;
            Diagnostics.debug("PORTAL_ARC_SHADER_READY");
        });
    }

    static int highlight(int rgb) {
        // A white-hot core keeps enough of the gun colour to read during the brief flash.
        int r = 196 + (rgb >> 16 & 255) * 59 / 255;
        int g = 196 + (rgb >> 8 & 255) * 59 / 255;
        int b = 196 + (rgb & 255) * 59 / 255;
        return r << 16 | g << 8 | b;
    }

    static void vertex(VertexConsumer out, Matrix4f pose, float x, float y, float z, int rgb, int alpha) {
        out.vertex(pose,x,y,z).color(rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, alpha).endVertex();
    }

    static void flatStrip(VertexConsumer out, Matrix4f pose, float ax, float ay, float bx, float by,
                          float width, int color, int alpha) {
        float dx = bx - ax, dy = by - ay;
        float length = (float)Math.sqrt(dx * dx + dy * dy);
        if (length < .0001F || alpha <= 0) return;
        float sx = -dy * width / length, sy = dx * width / length;
        vertex(out,pose,ax-sx,ay-sy,0,color,alpha);
        vertex(out,pose,ax+sx,ay+sy,0,color,alpha);
        vertex(out,pose,bx+sx,by+sy,0,color,alpha);
        vertex(out,pose,bx-sx,by-sy,0,color,alpha);
    }

    static void strip(VertexConsumer out, Matrix4f pose, Vec3 a, Vec3 b, Vec3 sideways, int color,
                      int startAlpha, int endAlpha) {
        point(out,pose,a.subtract(sideways),color,startAlpha);
        point(out,pose,a.add(sideways),color,startAlpha);
        point(out,pose,b.add(sideways),color,endAlpha);
        point(out,pose,b.subtract(sideways),color,endAlpha);
    }

    private static void point(VertexConsumer out, Matrix4f pose, Vec3 p, int color, int alpha) {
        vertex(out,pose,(float)p.x,(float)p.y,(float)p.z,color,alpha);
    }
}
