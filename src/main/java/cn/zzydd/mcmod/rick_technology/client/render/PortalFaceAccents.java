package cn.zzydd.mcmod.rick_technology.client.render;

import cn.zzydd.mcmod.rick_technology.portal.PortalEntity;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;

/** Finite bursts on the same portal plane as the disc, including detached performance doors. */
final class PortalFaceAccents {
    static final float COLLAPSED = .73F;
    private PortalFaceAccents() {}

    static void render(PortalEntity portal, Matrix4f pose, MultiBufferSource buffers,
                       float progress, boolean opening, boolean closing, float radius) {
        int detail = cn.zzydd.mcmod.rick_technology.client.screen.GearPreferences.quality();
        int color = portal.baseColor();
        int highlight = portal.facePalette().highlight() >= 0 ? portal.facePalette().highlight() : PortalFxGeometry.highlight(color);
        long seed = portal.getUUID().getLeastSignificantBits();
        if (opening && progress >= .25F && progress < .55F) {
            droplets(buffers.getBuffer(PortalFxGeometry.TYPE), pose, (progress - .25F) / .30F,
                    color, highlight, seed, .53F, detail == 3 ? 10 : detail == 2 ? 5 : 2);
        }
        if (opening && progress > .51F && progress < .99F && radius > 0) {
            arcs(buffers.getBuffer(PortalFxGeometry.ARC), pose, (progress - .51F) / .48F,
                    radius, color, highlight, seed, detail);
        }
        if (closing && progress >= COLLAPSED && progress < 1) {
            // Local origin is the face center, including wall, floor and ceiling doors.
            closingSplash(buffers.getBuffer(PortalFxGeometry.TYPE), pose, (progress-COLLAPSED)/(1F-COLLAPSED),
                    color, highlight, seed ^ 0xD524L, detail);
        }
    }

    private static void arcs(VertexConsumer out, Matrix4f pose, float age, float extent,
                             int color, int highlight, long seed, int detail) {
        int beat = (int)(age * 4);
        float envelope = Mth.sin((age * 4 - beat) * Mth.PI);
        int alpha = Math.round(255 * Mth.sqrt(Math.max(envelope, 0)) * (1 - .35F * age));
        // The brightest part reaches white with ordinary transparency, independent of the backdrop.
        int coreAlpha = Math.min(255, alpha * 3 / 2);
        for (int bolt = 0; bolt < (detail == 3 ? 2 : 1); bolt++) {
            long key = seed + 79 * beat + 51 * bolt;
            float start = random(key) * Mth.TWO_PI + age * 1.8F;
            float x = Mth.cos(start) * extent * .78F, y = Mth.sin(start) * extent * .78F;
            for (int s = 1; s <= (detail > 1 ? 6 : 3); s++) {
                float angle = start + s * .31F;
                float radius = .62F + .30F * random(key + s);
                float nextX = Mth.cos(angle) * extent * radius;
                float nextY = Mth.sin(angle) * extent * radius;
                PortalFxGeometry.flatStrip(out,pose,x,y,nextX,nextY,.084F,color,alpha/4);
                PortalFxGeometry.flatStrip(out,pose,x,y,nextX,nextY,.041F,highlight,alpha*2/3);
                PortalFxGeometry.flatStrip(out,pose,x,y,nextX,nextY,.021F,0xFFFFFF,coreAlpha);
                x = nextX; y = nextY;
            }
        }
    }

    private static void droplets(VertexConsumer out, Matrix4f pose, float age, int color, int highlight,
                                 long seed, float extent, int count) {
        float core = .12F * Math.max(0, 1 - age * 3);
        PortalFxGeometry.flatStrip(out,pose,-core,0,core,0,core*.69F,highlight,
                Math.round(202 * (1 - age)));
        for (int i = 0; i < count; i++) {
            float angle = (i + random(seed + i)) * (Mth.TWO_PI / count);
            float distance = (.075F + extent * age) * (.43F + .57F * random(seed + count + i));
            float x = Mth.cos(angle) * distance;
            float y = Mth.sin(angle) * distance - age * age * .23F;
            float width = (.027F + .018F * random(seed + 47 + i)) * (1 - .65F * age);
            int alpha = Math.round(193 * (1 - age));
            PortalFxGeometry.flatStrip(out,pose,x*.84F,y*.84F,x,y,width,color,alpha);
            PortalFxGeometry.flatStrip(out,pose,x*.94F,y*.93F,x,y,width*.43F,highlight,alpha);
        }
    }

    private static void closingSplash(VertexConsumer out, Matrix4f pose, float age, int color,
                                      int highlight, long seed, int detail) {
        float travel = age*(2F-age);
        float fade = 1F-(float)Mth.smoothstep(Mth.clamp((age-.60F)/.40F,0F,1F));
        for (int i=0;i<(detail == 3 ? 11 : detail == 2 ? 6 : 3);i++) {
            float angle = (i+random(seed+i))*(Mth.TWO_PI/11);
            float dx=Mth.cos(angle), dy=Mth.sin(angle);
            float radius=travel*(.42F+.69F*random(seed+17+i));
            float x=dx*radius, y=dy*radius-.19F*age*age;
            float tail=Math.min(radius,(.10F+.14F*random(seed+39+i))*(1F-.52F*age));
            float width=tail*(.20F+.085F*random(seed+53+i));
            int alpha=Math.round(238F*fade);
            // Pointed tail, broad shoulders and a small rounded nose on the portal plane.
            PortalFxGeometry.vertex(out,pose,x-dx*tail,y-dy*tail,0,color,alpha/2);
            PortalFxGeometry.vertex(out,pose,x-dy*width,y+dx*width,0,color,alpha);
            PortalFxGeometry.vertex(out,pose,x+dx*width,y+dy*width,0,color,alpha);
            PortalFxGeometry.vertex(out,pose,x+dy*width,y-dx*width,0,color,alpha);
            PortalFxGeometry.flatStrip(out,pose,x-.38F*tail*dx,y-.38F*tail*dy,x,y,width*.38F,highlight,alpha);
        }
    }

    private static float random(long seed) {
        long mixed = seed * 0x9E3779B97F4A7C15L;
        return ((mixed ^ (mixed >>> 27)) >>> 48) / 65535F;
    }
}
