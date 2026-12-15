package cn.zzydd.mcmod.rick_technology.client.render;

import cn.zzydd.mcmod.rick_technology.client.PortalTransitClient;
import cn.zzydd.mcmod.rick_technology.portal.PortalEntity;
import cn.zzydd.mcmod.rick_technology.portal.PortalFootprint;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.util.Mth;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.phys.Vec3;
import java.util.Arrays;
import java.util.List;

/** Tessellate a face only while it is being pushed. UVs travel with the stretched membrane. */
final class PortalMembrane {
    private static final int DIVISIONS = 8;
    private static final int REST_DEPTH = 128;

    private PortalMembrane() {}

    private interface FaceVertex {
        void add(float x, float y, float u, float v, int depth);
        default void peek(float x,float y,float u,float v,float z) {
            add(x,y,u,v,REST_DEPTH+Math.round(127*z));
        }
    }

    static void draw(VertexConsumer out, PoseStack.Pose pose, float radius, PortalTransitClient.Membrane membrane) {
        // The private shader decodes signed depth from the vertex alpha channel.
        mesh(radius, membrane, (x,y,u,v,depth) -> out.vertex(pose.pose(),x,y,0).uv(u,v).color(0,0,0,depth)
                .normal(pose.normal(),0,0,1).endVertex());
    }

    static void drawEntity(VertexConsumer out, PoseStack.Pose pose, float radius, PortalTransitClient.Membrane membrane,
                           PortalEntity portal, Vec3 camera, float partial) {
        if (membrane == null) {
            flat(radius,(x,y,u,v,depth) -> entityVertex(out,pose,x,y,0,u,v));
            return;
        }
        drawWorld(radius,membrane,portal,camera,partial,
                (x,y,z,u,v) -> entityVertex(out,pose,x,y,z,u,v));
    }

    static void drawNative(VertexConsumer out,PoseStack.Pose pose,float radius,PortalTransitClient.Membrane membrane,
                           PortalEntity portal,Vec3 camera,float partial){
        if(!hasObservation(membrane)) {
            draw(out,pose,radius,membrane);
        } else {
            drawWorld(radius,membrane,portal,camera,partial,(x,y,z,u,v) ->
                    out.vertex(pose.pose(),x,y,z).uv(u,v).color(0,0,0,REST_DEPTH)
                            .normal(pose.normal(),0,0,1).endVertex());
        }
    }

    private static void entityVertex(VertexConsumer out,PoseStack.Pose pose,float x,float y,float z,float u,float v) {
        out.vertex(pose.pose(),x,y,z).color(255,255,255,255).uv(u,v)
                .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(LightTexture.FULL_BRIGHT)
                .normal(pose.normal(),0,0,1).endVertex();
    }

    /** Scratch space owned by this renderer. Only a deformed face with two materials needs replay. */
    static final class EntityLayers {
        private float[] vertices = new float[0];
        private int size;

        void draw(MultiBufferSource buffers,PortalFaceTexture.Layers layers,PoseStack.Pose pose,float radius,
                  PortalTransitClient.Membrane membrane,PortalEntity portal,Vec3 camera,float partial) {
            var base = buffers.getBuffer(layers.paint());
            if (layers.emission() == null || membrane == null) {
                drawEntity(base,pose,radius,membrane,portal,camera,partial);
                if (layers.emission() != null)
                    drawEntity(buffers.getBuffer(layers.emission()),pose,radius,null,portal,camera,partial);
                return;
            }
            try {
                drawWorld(radius,membrane,portal,camera,partial,this::add);
                write(base,pose);
                // Requesting the second material can flush the first buffer.
                write(buffers.getBuffer(layers.emission()),pose);
            } finally {
                size = 0;
            }
        }

        private void add(float x,float y,float z,float u,float v) {
            if (size + 5 > vertices.length) vertices = Arrays.copyOf(vertices,Math.max(5 * 256,2 * vertices.length));
            vertices[size++] = x;
            vertices[size++] = y;
            vertices[size++] = z;
            vertices[size++] = u;
            vertices[size++] = v;
        }

        private void write(VertexConsumer out,PoseStack.Pose pose) {
            for (int i = 0; i < size; i += 5)
                entityVertex(out,pose,vertices[i],vertices[i+1],vertices[i+2],vertices[i+3],vertices[i+4]);
        }
    }

    private static void drawWorld(float radius,PortalTransitClient.Membrane membrane,
                                  PortalEntity portal,Vec3 camera,float partial,PortalHeadCutout.Output vertex) {
        Vec3 delta = camera.subtract(portal.apertureCenter(partial));
        // Camera in the same local face axes as PortalRenderer.orient.
        Vec3 eye = switch (portal.normal()) {
            case SOUTH -> delta;
            case NORTH -> new Vec3(-delta.x,delta.y,-delta.z);
            case EAST -> new Vec3(-delta.z,delta.y,delta.x);
            case WEST -> new Vec3(delta.z,delta.y,-delta.x);
            case UP -> new Vec3(delta.x,-delta.z,delta.y);
            case DOWN -> new Vec3(delta.x,delta.z,-delta.y);
        };
        if (hasObservation(membrane)) {
            var masks=new java.util.ArrayList<PortalHeadCutout>();
            for(var dent:membrane.observationContacts()) {
                if(dent.contact()==null || !dent.held())continue;
                var mask=dent.contact().cutout(eye,dent.x()*PortalFootprint.QUAD_RADIUS,
                        dent.y()*PortalFootprint.QUAD_RADIUS,dent.motion()<0?-1:1);
                if(mask!=null)masks.add(mask);
            }
            // Entry dents and released heads still need the same fine grid and floating-point
            // displacement. With no visible silhouette the cutout would emit every corner as-is.
            var cut = masks.isEmpty() ? vertex : new PortalHeadCutout.Mesh(masks, vertex);
            mesh(radius,membrane,new FaceVertex() {
                public void add(float x,float y,float u,float v,int depth) { cut.add(x,y,(depth-REST_DEPTH)/127f,u,v); }
                public void peek(float x,float y,float u,float v,float z) { cut.add(x,y,z,u,v); }
            });
            return;
        }
        // The original shader-pack entity material, including its backed-wall handling, is
        // used unchanged for ordinary doors and ordinary travellers.
        mesh(radius, membrane, (x,y,u,v,depth) -> {
            float z = (depth - REST_DEPTH) / 127f;
            if (z < 0 && eye.z > .001) {
                // Preserve the projected dent at the nominal wall depth, as portal_face.vsh does.
                double fraction = z / (z - eye.z);
                x += (float)((eye.x - x) * fraction);
                y += (float)((eye.y - y) * fraction);
                z = 0;
            }
            vertex.add(x,y,z,u,v);
        });
    }

    private static boolean hasObservation(PortalTransitClient.Membrane membrane) {
        return membrane != null && !membrane.observationContacts().isEmpty();
    }

    private static float[] knots(float radius,List<PortalTransitClient.Dent> contacts,boolean horizontal) {
        int base = contacts.isEmpty() ? DIVISIONS : Mth.clamp(Mth.ceil(radius * 14), DIVISIONS, 3 * DIVISIONS);
        int fine = Mth.clamp(Mth.ceil(2 * radius / (base * .038F)),1,4);
        int divisions = base * fine;
        float[] knots = new float[divisions+1];
        int count = 0;
        for(int i=0;i<=divisions;i++) {
            float t = i / (float)divisions;
            boolean include = i % fine == 0;
            if (!include) {
                float position=(horizontal ? 2*t-1 : 1-2*t)*radius;
                for(var dent : contacts) {
                    if (dent.contact() != null && Math.abs(position - (horizontal?dent.x():dent.y())
                            * PortalFootprint.QUAD_RADIUS) < .58F) { include=true; break; }
                }
            }
            if(include) knots[count++]=t;
        }
        return Arrays.copyOf(knots,count);
    }

    private static void flat(float radius, FaceVertex vertex) {
        vertex.add(-radius, radius, 0, 0, REST_DEPTH);
        vertex.add(-radius, -radius, 0, 1, REST_DEPTH);
        vertex.add(radius, -radius, 1, 1, REST_DEPTH);
        vertex.add(radius, radius, 1, 0, REST_DEPTH);
    }

    private static void mesh(float radius, PortalTransitClient.Membrane membrane, FaceVertex vertex) {
        if (membrane == null) flat(radius,vertex);
        else deformedMesh(radius,membrane,vertex);
    }

    private static void deformedMesh(float radius,PortalTransitClient.Membrane membrane,FaceVertex vertex) {
        var contacts = membrane.observationContacts();
        float[] rows=knots(radius,contacts,false), columns=knots(radius,contacts,true);
        boolean observed = !contacts.isEmpty();
        int stride = columns.length * 3;
        float[] points = new float[2 * stride];
        int upper = 0, lower = stride;
        bendRow(points,upper,columns,rows[0],radius,membrane,observed);
        for (int row = 0; row < rows.length-1; row++) {
            float top = rows[row], bottom = rows[row+1];
            bendRow(points,lower,columns,bottom,radius,membrane,observed);
            for (int column = 0; column < columns.length-1; column++) {
                float left = columns[column], right = columns[column+1];
                int i = column * 3;
                corner(vertex,points,upper+i,left,top,observed);
                corner(vertex,points,lower+i,left,bottom,observed);
                corner(vertex,points,lower+i+3,right,bottom,observed);
                corner(vertex,points,upper+i+3,right,top,observed);
            }
            int swap = upper;
            upper = lower;
            lower = swap;
        }
    }

    private static void corner(FaceVertex vertex,float[] points,int i,float u,float v,boolean observed) {
        if (observed) vertex.peek(points[i],points[i+1],u,v,points[i+2]);
        else vertex.add(points[i],points[i+1],u,v,(int)points[i+2]);
    }

    private static void bendRow(float[] points,int start,float[] columns,float v,float radius,
                                PortalTransitClient.Membrane membrane,boolean observed) {
        for (int i = 0; i < columns.length; i++)
            bend(points,start+3*i,radius,columns[i],v,membrane,observed);
    }

    // 这里是传送门门面绘制的核心算法，修改此处数值会影响传送门的呈现效果。
    private static void bend(float[] points,int i,float radius,float u,float v,
                             PortalTransitClient.Membrane membrane,boolean observed) {
        float x = 2 * u - 1, y = 1 - 2 * v;
        float edge = Mth.clamp((x*x + y*y - .45F) / .45F, 0, 1);
        float rim = 1 - edge * edge * (3 - 2 * edge);
        float dx = 0, dy = 0, depth = 0;
        var first = membrane.first();
        if (first != null) {
            float weight = profile(x, y, first) * rim;
            dx = (first.x() - x) * weight * first.pull();
            dy = (first.y() - y) * weight * first.pull();
            depth = weight * first.depth();
        }
        var second = membrane.second();
        if (second != null) {
            float weight = profile(x, y, second) * rim;
            dx += (second.x() - x) * weight * second.pull();
            dy += (second.y() - y) * weight * second.pull();
            depth += weight * second.depth();
        }
        // The same contacts are sampled at every knot. The client supplies random-access
        // lists, so use the original order without allocating two iterators per sample.
        var contacts = membrane.observationContacts();
        for (int index = 0; index < contacts.size(); index++) {
            var contact = contacts.get(index);
            if (contact.outlet()) continue;
            // Packet coordinates are on the full-size face. Preserve their world location while
            // a held close changes the radius; the texture still clips transparent pixels.
            float ox = contact.x() * PortalFootprint.QUAD_RADIUS / radius - x;
            float oy = contact.y() * PortalFootprint.QUAD_RADIUS / radius - y;
            float influence = Math.max(0, 1 - (ox * ox + oy * oy) * radius * radius / (.43F * .43F));
            float weight = influence * influence;
            dx += ox * weight * rim * contact.pull();
            dy += oy * weight * rim * contact.pull();
            depth += weight * contact.depth();
        }
        float worldX = radius * (x + .54F * dx), worldY = radius * (y + .54F * dy);
        float worldDepth = Mth.clamp(depth, -.97F, .97F) * Mth.clamp(radius, 0, 1);
        float exitWeight=0, exitDepth=0;
        boolean heldExit=false;
        for (int index = 0; index < contacts.size(); index++) {
            var dent = contacts.get(index);
            var contact=dent.contact();
            if(contact==null || heldExit && !dent.held())continue;
            double ox=worldX-dent.x()*PortalFootprint.QUAD_RADIUS, oy=worldY-dent.y()*PortalFootprint.QUAD_RADIUS;
            if (Math.abs(ox)>PortalHeadContact.MAX_REACH || Math.abs(oy)>PortalHeadContact.MAX_REACH)continue;
            float silhouette=contact.silhouette(ox,oy);
            float weight=contact.weight(ox,oy,silhouette);
            if(weight<=0 || !(dent.held()&&!heldExit || weight>exitWeight))continue;
            heldExit=dent.held();exitWeight=weight;
            exitDepth=contact.height(ox,oy,silhouette)*dent.motion();
        }
        float z = Mth.clamp(Mth.lerp(exitWeight,worldDepth,exitDepth),-.97F,.97F);
        points[i] = worldX;
        points[i+1] = worldY;
        points[i+2] = observed ? z : REST_DEPTH+Math.round(127*z);
    }

    private static float profile(float x, float y, PortalTransitClient.Dent dent) {
        float dx = x - dent.x(), dy = y - dent.y();
        float falloff = Math.max(0, 1 - (dx*dx + dy*dy) / .84F);
        return falloff * falloff;
    }

}
