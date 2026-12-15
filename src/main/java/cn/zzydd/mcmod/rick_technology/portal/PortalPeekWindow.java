package cn.zzydd.mcmod.rick_technology.portal;

import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.awt.geom.Area;
import java.awt.geom.Path2D;
import java.awt.geom.PathIterator;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Intersection of the two physical openings in a common tangent plane. All coordinates
 * used for polygon clipping are local, including for portals at extreme world coordinates. */
final class PortalPeekWindow {
    private static final double EPS = 1e-6;
    private final ServerPlayer player;
    private final Plane entry, exit;
    private final Vec3 eye, priorSurface;

    PortalPeekWindow(ServerPlayer player, PortalEntity source, PortalEntity target,
                     Vec3 inward, Vec3 outward, Vec3 eye, Vec3 priorSurface) {
        this.player = player;
        this.eye = eye;
        this.priorSurface = priorSurface;
        entry = new Plane(source, inward);
        exit = new Plane(target, outward);
    }

    private record Plane(PortalEntity portal, Vec3 n, Vec3 u, Vec3 v) {
        Plane(PortalEntity portal, Vec3 n) { this(portal, n, right(n), n.cross(right(n))); }
        private static Vec3 right(Vec3 n) {
            return Math.abs(n.y) > .5 ? new Vec3(1, 0, 0) : new Vec3(n.z, 0, -n.x);
        }
        Vec3 local(Vec3 p) {
            Vec3 d = p.subtract(portal.position());
            return new Vec3(d.dot(u), d.dot(v), d.dot(n));
        }
        Vec3 world(double x, double y, double z) {
            return portal.position().add(u.scale(x)).add(v.scale(y)).add(n.scale(z));
        }
        AABB local(AABB box) {
            return new AABB(local(new Vec3(box.minX, box.minY, box.minZ)), local(new Vec3(box.maxX, box.maxY, box.maxZ)));
        }
        // A closing aperture is driven around the active head and its entry contact. Feeding
        // that smaller outline back into head placement would move the very head defining it.
        boolean contains(Vec3 p, boolean existing) {
            boolean retained = existing && portal.presentationClosing();
            Vec3 center = retained ? portal.position() : portal.apertureCenter(0);
            double scale = retained ? 1 : portal.visualScale(0);
            return scale > 0 && PortalFootprint.nearestPoint(portal.normal(), center, scale, p).distanceToSqr(p) < EPS * EPS;
        }
        Area face() {
            Area face = new Area();
            double scale = portal.visualScale(0);
            Direction.Axis axis = portal.normal().getAxis();
            Vec3 h = axis == Direction.Axis.X ? new Vec3(0, 0, 1) : new Vec3(1, 0, 0);
            Vec3 k = axis == Direction.Axis.Y ? new Vec3(0, 0, 1) : new Vec3(0, 1, 0);
            Vec3 center = portal.apertureCenter(0);
            for (var band : PortalFootprint.faceBands()) {
                Vec3 a = local(center.add(h.scale(scale * band.left())).add(k.scale(scale * band.bottom())));
                Vec3 b = local(center.add(h.scale(scale * band.right())).add(k.scale(scale * band.top())));
                face.add(rect(Math.min(a.x,b.x), Math.min(a.y,b.y), Math.max(a.x,b.x), Math.max(a.y,b.y)));
            }
            return face;
        }
    }

    boolean exposed(Vec3 surface) {
        Vec3 local = exit.local(surface);
        Vec3 from = entry.world(local.x, local.y, 0);
        boolean existing = priorSurface != null && priorSurface.distanceToSqr(surface) < EPS*EPS;
        return exit.contains(surface, existing) && entry.contains(from, existing) && PortalPeekContact.canSee(player, eye, from);
    }

    boolean clearConnection(Vec3 witness, Vec3 prior, Vec3 surface) {
        if (prior != null && prior.distanceToSqr(surface) < EPS*EPS) return true;
        Vec3 seed = prior == null ? entry.local(witness) : exit.local(prior);
        Vec3 point = exit.local(surface);
        // Empty bounding prisms prove a straight, exposed connection. If a wall touches
        // either prism the fallback clips real shapes and follows the connected opening.
        AABB sight = new AABB(entry.world(seed.x,seed.y,0),entry.world(point.x,point.y,0))
                .minmax(new AABB(eye,eye)).inflate(EPS);
        AABB onFace = new AABB(exit.world(seed.x,seed.y,EPS),surface.add(exit.n.scale(EPS))).inflate(EPS*.5);
        return !entry.portal.level().getBlockCollisions(player,sight).iterator().hasNext()
                && !exit.portal.level().getBlockCollisions(player,onFace).iterator().hasNext();
    }

    Vec3 nearest(Vec3 preferred, Vec3 previous, Vec3 witness, Vec3 look) {
        Area visible = entry.face();
        Vec3 eyes = entry.local(eye);
        double r = PortalEntity.BOUNDS_RADIUS + .02;
        AABB entryRegion = new AABB(entry.world(-r, -r, 0), entry.world(r, r, 0)).minmax(new AABB(eye, eye)).inflate(.001);
        if (!loaded(entry, entryRegion)) return null;
        for (var shape : entry.portal.level().getBlockCollisions(player, entryRegion)) {
            for (AABB box : shape.toAabbs()) subtractShadow(visible, entry.local(box).inflate(EPS), eyes);
        }
        Vec3 entrySeed = previous == null ? entry.local(witness) : exit.local(previous);
        visible = component(visible,entrySeed.x,entrySeed.y);
        if (visible == null) return null;
        visible.intersect(exit.face());
        double rear = PortalPeekSurface.rearExtent(player, look, exit.n);
        double halfU = PortalPeekSurface.rearExtent(player, look, exit.u);
        double halfV = PortalPeekSurface.rearExtent(player, look, exit.v);
        double far = rear * 2 + PortalPeekSurface.CLEARANCE + PortalPeekSurface.EXIT_STROKE;
        AABB sweep = new AABB(exit.world(-r-halfU, -r-halfV, 0), exit.world(r+halfU, r+halfV, far)).inflate(.001);
        if (!loaded(exit, sweep)) return null;
        Area blockedHead = new Area();
        for (var shape : exit.portal.level().getBlockCollisions(player, sweep)) {
            for (AABB box : shape.toAabbs()) {
                AABB b = exit.local(box);
                if (b.maxZ <= EPS || b.minZ >= far) continue;
                if (b.minZ < PortalPeekSurface.CLEARANCE)
                    visible.subtract(rect(b.minX,b.minY,b.maxX,b.maxY));
                if (b.maxZ > PortalPeekSurface.CLEARANCE)
                    blockedHead.add(rect(b.minX-halfU-EPS,b.minY-halfV-EPS,b.maxX+halfU+EPS,b.maxY+halfV+EPS));
            }
        }
        Vec3 want = exit.local(preferred);
        Vec3 seed = previous != null ? exit.local(previous) : entrySeed;
        Area patch = component(visible, seed.x, seed.y);
        if (patch == null) return null;
        patch.subtract(blockedHead);
        Point2D.Double point = closest(patch, want.x, want.y);
        return point == null ? null : exit.world(point.x, point.y, 0);
    }

    private static boolean loaded(Plane plane, AABB bounds) {
        for (int x = (int)Math.floor(bounds.minX) >> 4; x <= (int)Math.floor(bounds.maxX) >> 4; x++)
            for (int z = (int)Math.floor(bounds.minZ) >> 4; z <= (int)Math.floor(bounds.maxZ) >> 4; z++)
                if (!plane.portal.level().hasChunk(x,z)) return false;
        return true;
    }

    private static Area rect(double x0,double y0,double x1,double y1) {
        return new Area(new Rectangle2D.Double(x0,y0,x1-x0,y1-y0));
    }

    /** The perspective silhouette of an axis-aligned box between the eye and the entrance
     * is the convex hull of its near and far rectangles projected onto the entrance plane. */
    private static void subtractShadow(Area face, AABB b, Vec3 eye) {
        if (Math.abs(eye.z) < EPS) return;
        double z0 = Math.max(Math.min(0, eye.z), b.minZ);
        double z1 = Math.min(Math.max(0, eye.z), b.maxZ);
        if (z0 >= z1) return;
        List<Point2D.Double> points = new ArrayList<>(8);
        for (double z : new double[]{z0,z1}) {
            double s = Math.abs(eye.z) / Math.max(EPS, Math.abs(eye.z-z));
            for (double x : new double[]{b.minX,b.maxX}) for (double y : new double[]{b.minY,b.maxY})
                points.add(new Point2D.Double(eye.x + (x-eye.x)*s, eye.y + (y-eye.y)*s));
        }
        points.sort(Comparator.comparingDouble((Point2D.Double p) -> p.x).thenComparingDouble(p -> p.y));
        List<Point2D.Double> hull = new ArrayList<>();
        for (Point2D.Double p : points) addCorner(hull,p,0);
        int lower = hull.size()-1;
        for (int i = points.size()-2; i >= 0; i--) addCorner(hull,points.get(i),lower);
        if (hull.size() >= 4) face.subtract(new Area(polygon(hull)));
    }

    private static void addCorner(List<Point2D.Double> hull, Point2D.Double p, int start) {
        while (hull.size() >= start+2) {
            var a = hull.get(hull.size()-2);
            var b = hull.get(hull.size()-1);
            if ((b.x-a.x)*(p.y-a.y) > (b.y-a.y)*(p.x-a.x)) break;
            hull.remove(hull.size()-1);
        }
        hull.add(p);
    }

    private static Path2D.Double polygon(List<Point2D.Double> points) {
        Path2D.Double path = new Path2D.Double();
        path.moveTo(points.get(0).x, points.get(0).y);
        for (int i = 1; i < points.size(); i++) path.lineTo(points.get(i).x,points.get(i).y);
        path.closePath();
        return path;
    }

    private static List<List<Point2D.Double>> outlines(Area area) {
        List<List<Point2D.Double>> loops = new ArrayList<>();
        List<Point2D.Double> loop = null;
        double[] p = new double[6];
        for (PathIterator it = area.getPathIterator(null); !it.isDone(); it.next()) {
            int type = it.currentSegment(p);
            if (type == PathIterator.SEG_MOVETO) { loop = new ArrayList<>(); loops.add(loop); }
            if (type != PathIterator.SEG_CLOSE) loop.add(new Point2D.Double(p[0],p[1]));
        }
        return loops;
    }

    private static Area component(Area visible, double x, double y) {
        List<Area> solids = new ArrayList<>(), holes = new ArrayList<>();
        for (var points : outlines(visible)) {
            double winding = 0;
            var a = points.get(points.size()-1);
            for (var b : points) { winding += a.x*b.y-a.y*b.x; a=b; }
            (winding < 0 ? solids : holes).add(new Area(polygon(points)));
        }
        Area best = null;
        double distance = Double.POSITIVE_INFINITY;
        for (Area solid : solids) {
            for (Area hole : holes) {
                // Exclude enclosed voids without deleting a separate island inside a void.
                Area outside = new Area(hole);
                outside.subtract(solid);
                if (outside.isEmpty()) solid.subtract(hole);
            }
            var near = closest(solid,x,y);
            if (near == null) continue;
            double d = near.distanceSq(x,y);
            if (d < distance) { distance=d; best=solid; }
        }
        return best;
    }

    private static Point2D.Double closest(Area area, double x, double y) {
        if (area.contains(x,y)) return new Point2D.Double(x,y);
        Point2D.Double best = null;
        double distance = Double.POSITIVE_INFINITY;
        for (var loop : outlines(area)) {
            var a = loop.get(loop.size()-1);
            for (var b : loop) {
                double dx=b.x-a.x, dy=b.y-a.y, length=dx*dx+dy*dy;
                if (length > 0) {
                    double t = Math.max(0, Math.min(1, ((x-a.x)*dx+(y-a.y)*dy)/length));
                    double px=a.x+t*dx, py=a.y+t*dy;
                    // Step microscopically into the chosen side at corner/edge ties.
                    for (int i=-1;i<=1;i++) for (int j=-1;j<=1;j++) {
                        double u=px+i*EPS, v=py+j*EPS, d=(x-u)*(x-u)+(y-v)*(y-v);
                        if (d < distance && area.contains(u,v)) { distance=d; best=new Point2D.Double(u,v); }
                    }
                }
                a=b;
            }
        }
        return best;
    }
}
