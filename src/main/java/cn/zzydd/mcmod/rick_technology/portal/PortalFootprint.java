package cn.zzydd.mcmod.rick_technology.portal;

import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.List;

/** The approved 128-texel collision grid has a 60-texel radius. The animated face is decorative. */
public final class PortalFootprint {
    public static final double RADIUS = 1.65;
    public static final double WALL_HALF_THICKNESS = 0.12;
    public static final double TEXEL = RADIUS / 60;
    public static final float QUAD_RADIUS = (float)(64 * TEXEL);
    private static final List<Band> BANDS = bands();
    private static final double EPSILON = 1e-8;

    record Band(double left, double right, double bottom, double top) {}
    private PortalFootprint() {}

    static List<Band> faceBands() { return BANDS; }

    private static List<Band> bands() {
        var result = new ArrayList<Band>();
        for (int row = -60; row < 60; row++) {
            double y = row + .5;
            int width = (int)Math.floor(Math.sqrt(3600 - y * y) + .5);
            double left = -width * TEXEL, right = width * TEXEL;
            if (!result.isEmpty() && result.get(result.size()-1).left == left) {
                Band previous = result.remove(result.size()-1);
                result.add(new Band(left, right, previous.bottom, (row + 1) * TEXEL));
            } else {
                result.add(new Band(left, right, row * TEXEL, (row + 1) * TEXEL));
            }
        }
        return List.copyOf(result);
    }

    /** Shapes for the vanilla movement solver, in world coordinates. Use the same rows as sweeps.
     * If a wall appears across a body, stop further penetration at its current leading edge.
     * A body resting precisely astride the centre can leave on either side. */
    public static void addWallShapes(List<VoxelShape> out, Direction normal, Vec3 origin, double scale,
                                     AABB body, AABB sweep) {
        if (scale <= 0) return;
        Direction.Axis axis = normal.getAxis();
        double middle = axis.choose(origin.x, origin.y, origin.z);
        double low = middle - WALL_HALF_THICKNESS, high = middle + WALL_HALF_THICKNESS;
        double bodyMin = axis.choose(body.minX, body.minY, body.minZ);
        double bodyMax = axis.choose(body.maxX, body.maxY, body.maxZ);
        if (bodyMin < high && bodyMax > low && intersects(normal, origin, scale, body, WALL_HALF_THICKNESS)) {
            double side = (bodyMin + bodyMax) * .5 - middle;
            if (Math.abs(side) <= EPSILON) return;
            if (side > 0) {
                high = bodyMin;
                low = high - 2 * WALL_HALF_THICKNESS;
            } else {
                low = bodyMax;
                high = low + 2 * WALL_HALF_THICKNESS;
            }
        }
        // Filter in world coordinates, using the same strict overlap as AABB.intersects.
        // Subtracting the origin first can change a contact at a distant coordinate.
        if (low >= axis.choose(sweep.maxX, sweep.maxY, sweep.maxZ)
                || high <= axis.choose(sweep.minX, sweep.minY, sweep.minZ)) return;
        double v = axis == Direction.Axis.Y ? origin.z : origin.y;
        double minV = axis == Direction.Axis.Y ? sweep.minZ : sweep.minY;
        double maxV = axis == Direction.Axis.Y ? sweep.maxZ : sweep.maxY;
        for (Band band : BANDS) {
            if (v + band.top * scale <= minV) continue;
            if (v + band.bottom * scale >= maxV) break;
            double left = band.left * scale, right = band.right * scale;
            double bottom = band.bottom * scale, top = band.top * scale;
            AABB strip = switch (axis) {
                case X -> new AABB(low, origin.y + bottom, origin.z + left, high, origin.y + top, origin.z + right);
                case Y -> new AABB(origin.x + left, low, origin.z + bottom, origin.x + right, high, origin.z + top);
                case Z -> new AABB(origin.x + left, origin.y + bottom, low, origin.x + right, origin.y + top, high);
            };
            if (strip.intersects(sweep)) out.add(Shapes.create(strip));
        }
    }

    /** Exact segment against the swept box expanded face strips. Returns the earliest t or -1. */
    public static double sweep(Direction normal, Vec3 origin, double scale, Vec3 from, Vec3 to,
                               double halfX, double halfY, double halfZ, double thickness) {
        if (scale <= 0) return -1;
        Direction.Axis axis = normal.getAxis();
        Vec3 a = from.subtract(origin), delta = to.subtract(from);
        double u = axis == Direction.Axis.X ? a.z : a.x;
        double v = axis == Direction.Axis.Y ? a.z : a.y;
        double du = axis == Direction.Axis.X ? delta.z : delta.x;
        double dv = axis == Direction.Axis.Y ? delta.z : delta.y;
        double hu = axis == Direction.Axis.X ? halfZ : halfX;
        double hv = axis == Direction.Axis.Y ? halfZ : halfY;
        double w = axis.choose(a.x, a.y, a.z);
        double dw = axis.choose(delta.x, delta.y, delta.z);
        double hw = axis.choose(halfX, halfY, halfZ) + thickness;
        double enter = lower(w, dw, -hw, hw), leave = upper(w, dw, -hw, hw);
        if (enter > leave || enter > 1 || leave < 0) return -1;
        double earliest = Math.max(0, enter);
        if (Math.abs(dv) < EPSILON && hv >= 0) {
            // At a fixed row coordinate the overlapping strips are nested. The strip
            // closest to the equator covers their union, including both shared texel edges.
            int lo = BANDS.size() / 2, hi = BANDS.size();
            while (lo < hi) {
                int mid = (lo + hi) >>> 1;
                if (BANDS.get(mid).top * scale + hv < Math.abs(v)) lo = mid + 1;
                else hi = mid;
            }
            if (lo == BANDS.size()) return -1;
            Band band = BANDS.get(lo);
            double l = band.left * scale - hu, r = band.right * scale + hu;
            double start = Math.max(earliest, lower(u, du, l, r));
            return start <= Math.min(1, Math.min(leave, upper(u, du, l, r))) ? start : -1;
        }
        double first = Double.POSITIVE_INFINITY;
        for (Band band : BANDS) {
            double l = band.left * scale - hu, r = band.right * scale + hu;
            double b = band.bottom * scale - hv, t = band.top * scale + hv;
            double start = Math.max(0, Math.max(enter, Math.max(lower(u,du,l,r), lower(v,dv,b,t))));
            double end = Math.min(1, Math.min(leave, Math.min(upper(u,du,l,r), upper(v,dv,b,t))));
            if (start <= end && start < first) {
                // No other strip can precede first contact with the normal slab.
                if (start == earliest) return start;
                first = start;
            }
        }
        return Double.isFinite(first) ? first : -1;
    }

    private static double lower(double x, double dx, double min, double max) {
        if (Math.abs(dx) < EPSILON) return x >= min && x <= max ? Double.NEGATIVE_INFINITY : Double.POSITIVE_INFINITY;
        return ((dx > 0 ? min : max) - x) / dx;
    }

    private static double upper(double x, double dx, double min, double max) {
        if (Math.abs(dx) < EPSILON) return x >= min && x <= max ? Double.POSITIVE_INFINITY : Double.NEGATIVE_INFINITY;
        return ((dx > 0 ? max : min) - x) / dx;
    }

    public static boolean intersects(Direction normal, Vec3 origin, double scale, AABB box, double thickness) {
        Vec3 center = box.getCenter();
        return sweep(normal, origin, scale, center, center,
                box.getXsize() * .5, box.getYsize() * .5, box.getZsize() * .5, thickness) >= 0;
    }

    /** Nearest point in the actual pixel face, excluding the transparent corners of the quad. */
    static Vec3 nearestPoint(Direction normal, Vec3 origin, double scale, Vec3 point) {
        Direction.Axis axis = normal.getAxis();
        Vec3 offset = point.subtract(origin);
        double u = axis == Direction.Axis.X ? offset.z : offset.x;
        double v = axis == Direction.Axis.Y ? offset.z : offset.y;
        double nearestU = 0, nearestV = 0, distance = Double.POSITIVE_INFINITY;
        for (Band band : BANDS) {
            double nextU = Math.max(band.left * scale, Math.min(band.right * scale, u));
            double nextV = Math.max(band.bottom * scale, Math.min(band.top * scale, v));
            double difference = Math.pow(nextU - u, 2) + Math.pow(nextV - v, 2);
            if (difference >= distance) continue;
            nearestU = nextU;
            nearestV = nextV;
            distance = difference;
        }
        return origin.add(switch (axis) {
            case X -> new Vec3(0, nearestV, nearestU);
            case Y -> new Vec3(nearestU, 0, nearestV);
            case Z -> new Vec3(nearestU, nearestV, 0);
        });
    }
}
