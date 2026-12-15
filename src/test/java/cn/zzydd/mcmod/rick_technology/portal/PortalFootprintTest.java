package cn.zzydd.mcmod.rick_technology.portal;

import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import java.util.ArrayList;

import javax.imageio.ImageIO;

/** Run against the dev JAR and the prepared 1.20.1 classpath; compares against the actual shipped image. */
public final class PortalFootprintTest {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static Vec3 orient(Direction.Axis axis, double u, double v, double depth) {
        return switch(axis) {
            case X -> new Vec3(depth,v,u);
            case Y -> new Vec3(u,depth,v);
            case Z -> new Vec3(u,v,depth);
        };
    }

    private static double wallLimit(Direction facing, Vec3 center, Vec3 start, double halfSize, double motion) {
        AABB box = new AABB(start, start).inflate(halfSize);
        Vec3 delta = orient(facing.getAxis(), 0, 0, motion);
        var shapes = new ArrayList<VoxelShape>();
        PortalFootprint.addWallShapes(shapes, facing, center, 1, box, box.expandTowards(delta));
        return Shapes.collide(facing.getAxis(), box, shapes, motion);
    }

    public static void main(String[] args) throws Exception {
        var url = PortalFootprintTest.class.getResource("/assets/rick_technology/textures/entity/portal_vortex.png");
        var image = ImageIO.read(url);
        check(image.getWidth()==128 && image.getHeight()==128,"128 x 128 approved reference");
        int opaque = 0;
        Vec3 center = new Vec3(30,64,-32);
        double texel = 3.3/120;
        for (Direction facing : Direction.values()) {
            for (int y=0;y<128;y++) for (int x=0;x<128;x++) {
                boolean solid = (image.getRGB(x,y) >>> 24) != 0;
                Vec3 front = center.add(orient(facing.getAxis(),(x-63.5)*texel,(63.5-y)*texel,1));
                Vec3 back = center.add(orient(facing.getAxis(),(x-63.5)*texel,(63.5-y)*texel,-1));
                double t = PortalFootprint.sweep(facing,center,1,front,back,0,0,0,0);
                check(solid ? Math.abs(t-.5)<1e-10 : t==-1, "alpha mismatch "+facing+" "+x+" "+y);
                if (solid) opaque++;
            }
        }
        check(opaque==11304*6, "approved area");
        // Last opaque pixel and its transparent neighbour of row 4. A partial shoulder may hit from outside.
        double y = (63.5-4)*texel;
        double x = (55.5-64)*texel;
        Vec3 front = center.add(x,y,1), back = center.add(x,y,-1);
        check(PortalFootprint.sweep(Direction.SOUTH,center,1,front,back,0,0,0,0)<0,"neighbour ray");
        check(PortalFootprint.sweep(Direction.SOUTH,center,1,front,back,.6*texel,.1*texel,.22,0)>0,"shoulder or boat corner");
        check(PortalFootprint.sweep(Direction.SOUTH,center,1,front,back,.1*texel,.1*texel,.22,0)<0,"transparent corner body");
        check(PortalFootprint.sweep(Direction.SOUTH,center,.25,front,back,.6*texel,.1*texel,.22,0)<0,"quarter-scale rim");
        Vec3 head = center.add(0,-2.75,0), jumped = head.add(0,1,0);
        check(PortalFootprint.sweep(Direction.SOUTH,center,1,head,jumped,.3,.9,.3,0)>0,"head rising into lower rim");
        for (Direction facing : Direction.values()) {
            Vec3 normal = orient(facing.getAxis(), 0, 0, 1);
            Vec3 approach = center.add(normal);
            double allowed = wallLimit(facing, center, approach, .3, -2);
            check(Math.abs(allowed + .58) < 1e-8, "native collision before entering face " + facing);
            Vec3 touching = approach.add(normal.scale(allowed));
            check(Math.abs(wallLimit(facing, center, touching, .3, -.2)) < 1e-8, "held motion has no oscillation");
            for (int sign : new int[]{1, -1}) {
                Vec3 overlap = center.add(normal.scale(.08 * sign));
                check(Math.abs(wallLimit(facing, center, overlap, .3, -.2 * sign)) < 1e-8, "no deeper penetration");
                check(Math.abs(wallLimit(facing, center, overlap, .3, .2 * sign) - .2 * sign) < 1e-8, "allow retreat");
            }
            Vec3 corner = center.add(orient(facing.getAxis(), 1.59, 1.59, 1));
            check(wallLimit(facing, center, corner, .015, -2) == -2, "no collision at transparent corner");
        }
        System.out.println("PASS six oriented collision walls: held motion, mixed-side overlaps, retreat and transparent corners");
        System.out.println("PASS 98304 oriented texel centres, 11304 solid per facing, partial shoulder, transparent corner, quarter-size and jumping head");
    }
}
