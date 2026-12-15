package cn.zzydd.mcmod.rick_technology.client;

import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector4f;

/** Projects door faces from the same camera and projection as the world render. */
final class PortalScreenProjection {
    private static final int SIDES = 64;
    private static final int CLIP_PLANES = 5;
    private static final double[] COS = new double[SIDES], SIN = new double[SIDES];
    static {
        for (int i = 0; i < SIDES; ++i) {
            double angle = i * (2 * Math.PI / SIDES);
            COS[i] = Math.cos(angle);
            SIN[i] = Math.sin(angle);
        }
    }

    private final Matrix4f transform = new Matrix4f();
    private Vec3 eye;
    private double aspect;
    private final Vector4f center = new Vector4f(), horizontal = new Vector4f(), vertical = new Vector4f();
    private final Vector4f[] samples = work(), clipped = work();

    void setCamera(Matrix4f projection, Matrix4f view, Vec3 eye, double aspect) {
        transform.set(projection).mul(view);
        this.eye = eye;
        this.aspect = aspect;
    }

    private static Vector4f[] work() {
        var polygon = new Vector4f[SIDES + CLIP_PLANES];
        for (int i = 0; i < polygon.length; ++i) polygon[i] = new Vector4f();
        return polygon;
    }

    double distanceSquared(Vec3 position, Direction normal, float radius) {
        if (radius <= 0) return Double.POSITIVE_INFINITY;
        transform.transform((float)(position.x - eye.x), (float)(position.y - eye.y), (float)(position.z - eye.z), 1, center);
        transform.transform(normal.getAxis() == Direction.Axis.X ? 0 : radius, 0,
                normal.getAxis() == Direction.Axis.X ? radius : 0, 0, horizontal);
        transform.transform(0, normal.getAxis().isVertical() ? 0 : radius,
                normal.getAxis().isVertical() ? radius : 0, 0, vertical);

        boolean needsClipping = false;
        for (int plane = 0; plane < CLIP_PLANES; ++plane) {
            double fromPlane = side(center, plane);
            var extent = Math.hypot(side(horizontal, plane), side(vertical, plane));
            if (fromPlane + extent < 0) return Double.POSITIVE_INFINITY;
            needsClipping |= fromPlane < extent;
        }
        if (hitsCenter()) return 0;
        // Clip in homogeneous coordinates before dividing by W. A nearby oblique door
        // can cross the near plane and still present a valid edge on the screen.
        for (int i = 0; i < SIDES; ++i) {
            samples[i].set(center).fma((float)COS[i], horizontal).fma((float)SIN[i], vertical);
        }
        var input = samples;
        var output = clipped;
        int count = SIDES;
        if (needsClipping) for (int plane = 0; plane < CLIP_PLANES; ++plane) {
            count = clip(input, output, count, plane);
            if (count == 0) return Double.POSITIVE_INFINITY;
            var temp = input;
            input = output;
            output = temp;
        }

        double best = Double.POSITIVE_INFINITY;
        var previous = input[count - 1];
        for (int i = 0; i < count; ++i) {
            var current = input[i];
            double ax = aspect * previous.x / previous.w, ay = previous.y / previous.w;
            double bx = aspect * current.x / current.w, by = current.y / current.w;
            double dx = bx - ax, dy = by - ay;
            double length = dx * dx + dy * dy;
            double along = length == 0 ? 0 : Math.max(0, Math.min(1, -(ax * dx + ay * dy) / length));
            double x = ax + along * dx, y = ay + along * dy;
            best = Math.min(best, x * x + y * y);
            previous = current;
        }
        return best;
    }

    private boolean hitsCenter() {
        // Solve for the point whose projected X and Y are both zero on the actual disk.
        // The polygon used for screen distance therefore cannot hide a crosshair hit at the rim.
        double determinant = (double)horizontal.x * vertical.y - (double)horizontal.y * vertical.x;
        if (determinant == 0) return false;
        double u = ((double)vertical.x * center.y - (double)vertical.y * center.x) / determinant;
        double v = ((double)horizontal.y * center.x - (double)horizontal.x * center.y) / determinant;
        return u * u + v * v <= 1 && side(center, 0) + u * side(horizontal, 0) + v * side(vertical, 0) >= 0;
    }

    private static int clip(Vector4f[] input, Vector4f[] output, int count, int plane) {
        int written = 0;
        var previous = input[count - 1];
        float from = side(previous, plane);
        for (int i = 0; i < count; ++i) {
            var next = input[i];
            float to = side(next, plane);
            if ((from < 0 && to > 0) || (from > 0 && to < 0)) {
                previous.lerp(next, from / (from - to), output[written++]);
            }
            if (to >= 0) output[written++].set(next);
            previous = next;
            from = to;
        }
        return written;
    }

    private static float side(Vector4f point, int plane) {
        // Deliberately leave the far plane out. Selection is based on screen space,
        // including owned doors beyond vanilla's entity tracking/render distances.
        return switch (plane) {
            case 0 -> point.w + point.z;
            case 1 -> point.w + point.x;
            case 2 -> point.w - point.x;
            case 3 -> point.w + point.y;
            default -> point.w - point.y;
        };
    }
}
