package cn.zzydd.mcmod.rick_technology.portal;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.NavigableMap;
import java.util.TreeMap;
import java.util.function.IntToDoubleFunction;

/** The protected path stores one aperture per played close tick so release can reverse that very path. */
final class PortalClosingAperture {
    record Pose(Vec3 center, float scale) {
        Pose lerp(Pose to, float partial) {
            return new Pose(center.lerp(to.center, partial), Mth.lerp(partial, scale, to.scale));
        }

        CompoundTag save() {
            var data = new CompoundTag();
            data.putDouble("X", center.x);
            data.putDouble("Y", center.y);
            data.putDouble("Z", center.z);
            data.putFloat("Scale", scale);
            return data;
        }

        static Pose read(CompoundTag data) {
            return new Pose(new Vec3(data.getDouble("X"), data.getDouble("Y"), data.getDouble("Z")),
                    data.getFloat("Scale"));
        }
    }

    record Step(int tick, Pose pose) {}

    private final Vec3 origin;
    private final float scale;
    private final int duration;
    private final IntToDoubleFunction directScale;
    private final NavigableMap<Integer, Pose> played = new TreeMap<>();
    private Step tail;

    PortalClosingAperture(Vec3 origin, float scale, int duration, IntToDoubleFunction directScale) {
        this.origin = origin;
        this.scale = scale;
        this.duration = duration;
        this.directScale = directScale;
    }

    Pose at(int tick) {
        return played.getOrDefault(tick, direct(tick));
    }

    private Pose direct(int tick) {
        return new Pose(origin, (float)directScale.applyAsDouble(tick));
    }

    static float remaining(float ticks, int duration) {
        float phase = Mth.clamp(ticks / duration, 0, 1);
        return 1 - phase * phase * phase;
    }

    Step advance(int tick, Pose guarded) {
        Pose current = at(tick);
        if (duration == 1 && guarded != null) return new Step(tick, current);
        // A changed guard can update the stationary fitting circle without consuming close time.
        int next = guarded == null ? Math.min(duration, tick + 1)
                : direct(tick).scale <= guarded.scale ? tick : Math.min(duration - 1, tick + 1);
        played.tailMap(next, false).clear();
        Pose pose;
        if (guarded == null) {
            if (tail == null || tick < tail.tick) tail = new Step(tick, current);
            int available = Math.max(1, duration - tail.tick);
            pose = new Pose(tail.pose.center, tail.pose.scale * remaining(next - tail.tick, available));
        } else {
            tail = null;
            float planned = direct(next).scale;
            float range = scale - guarded.scale;
            float pull = range > 0 ? Mth.clamp((scale - planned) / range, 0, 1) : 1;
            if (next == duration - 1) pull = 1;
            pose = new Pose(origin.lerp(guarded.center, pull),
                    pull == 1 ? guarded.scale : Math.max(planned, guarded.scale));
        }
        played.put(next, pose);
        return new Step(next, pose);
    }

    CompoundTag save() {
        var data = new CompoundTag();
        var samples = new ListTag();
        played.forEach((tick, pose) -> {
            var row = pose.save();
            row.putInt("Tick", tick);
            samples.add(row);
        });
        data.put("Samples", samples);
        if (tail != null) {
            var row = tail.pose.save();
            row.putInt("Tick", tail.tick);
            data.put("Tail", row);
        }
        return data;
    }

    void load(CompoundTag data) {
        for (Tag raw : data.getList("Samples", Tag.TAG_COMPOUND)) {
            var sample = (CompoundTag)raw;
            int tick = sample.getInt("Tick");
            if (tick >= 0 && tick <= duration) played.put(tick, Pose.read(sample));
        }
        if (data.contains("Tail", Tag.TAG_COMPOUND)) {
            var row = data.getCompound("Tail");
            tail = new Step(row.getInt("Tick"), Pose.read(row));
        }
    }

    static Pose cover(PortalEntity endpoint, List<PortalPeek.Session> sessions) {
        List<Vec3> points = new ArrayList<>(sessions.size() * 8);
        Vec3 normal = Vec3.atLowerCornerOf(endpoint.normal().getNormal());
        for (var peek : sessions) {
            var player = peek.player();
            var look = peek.look();
            Vec3 right = new Vec3(look.z, 0, -look.x);
            right = right.lengthSqr() > 1e-10 ? right.normalize() : new Vec3(1, 0, 0);
            Vec3 up = look.cross(right);
            double half = PortalPeekSurface.headHalfWidth(player.getItemBySlot(EquipmentSlot.HEAD),
                    player.isModelPartShown(PlayerModelPart.HAT));
            Vec3 exitOffset = peek.head().subtract(peek.target().position());
            for (int x = -1; x <= 1; x += 2) for (int y = -1; y <= 1; y += 2) for (int z = -1; z <= 1; z += 2) {
                Vec3 corner = exitOffset.add(right.scale(x * half)).add(up.scale(y * half)).add(look.scale(z * half));
                if (endpoint == peek.source()) corner = peek.unmapDirection(corner);
                points.add(corner.subtract(normal.scale(corner.dot(normal))));
            }
        }
        Circle fit = minimumCircle(points, normal);
        // The same 128-texel edge is sampled by the render and collision mask. Leave one texel
        // of room for its stepped outline to clear every projected equipment corner.
        float scale = (float)((Math.sqrt(fit.radiusSquared) + PortalFootprint.TEXEL) / PortalFootprint.RADIUS);
        return new Pose(endpoint.position().add(fit.center), scale);
    }

    private record Circle(Vec3 center, double radiusSquared) {
        boolean excludes(Vec3 p) { return center.distanceToSqr(p) > radiusSquared + 1e-9; }

        static Circle diameter(Vec3 a, Vec3 b) {
            return new Circle(a.lerp(b, .5), a.distanceToSqr(b) * .25);
        }

        static Circle through(Vec3 a, Vec3 b, Vec3 c) {
            Vec3 ab = b.subtract(a), ac = c.subtract(a), axis = ab.cross(ac);
            double area = axis.lengthSqr();
            if (area < 1e-12) return null;
            Vec3 offset = ac.cross(axis).scale(ab.lengthSqr()).add(axis.cross(ab).scale(ac.lengthSqr())).scale(.5 / area);
            return new Circle(a.add(offset), offset.lengthSqr());
        }
    }

    /** Incremental minimum enclosing circle with at most three boundary points in this plane. */
    private static Circle minimumCircle(List<Vec3> points, Vec3 normal) {
        Circle fit = new Circle(Vec3.ZERO, 0);
        for (int i = 0; i < points.size(); i++) {
            Vec3 a = points.get(i);
            if (!fit.excludes(a)) continue;
            fit = new Circle(a, 0);
            for (int j = 0; j < i; j++) {
                Vec3 b = points.get(j);
                if (!fit.excludes(b)) continue;
                fit = twoBoundaryPoints(points.subList(0, j + 1), a, b, normal);
            }
        }
        return fit;
    }

    private static Circle twoBoundaryPoints(List<Vec3> points, Vec3 a, Vec3 b, Vec3 normal) {
        Circle diameter = Circle.diameter(a, b), left = null, right = null;
        double farLeft = Double.NEGATIVE_INFINITY, farRight = Double.POSITIVE_INFINITY;
        Vec3 chord = b.subtract(a);
        for (Vec3 point : points) {
            if (!diameter.excludes(point)) continue;
            Circle candidate = Circle.through(a, b, point);
            if (candidate == null) continue;
            double side = chord.cross(point.subtract(a)).dot(normal);
            double offset = chord.cross(candidate.center.subtract(a)).dot(normal);
            if (side > 0 && offset > farLeft) {
                left = candidate;
                farLeft = offset;
            } else if (side < 0 && offset < farRight) {
                right = candidate;
                farRight = offset;
            }
        }
        if (left == null) return right == null ? diameter : right;
        return right == null || left.radiusSquared <= right.radiusSquared ? left : right;
    }
}
