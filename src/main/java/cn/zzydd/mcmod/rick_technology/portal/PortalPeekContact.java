package cn.zzydd.mcmod.rick_technology.portal;

import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Shared sweep for the local prediction and the independently validated server contact. */
public final class PortalPeekContact {
    private static final double EPSILON = 1e-6;
    static final double CONTACT_TOLERANCE = 0.002;
    private static final double WALL = PortalFootprint.WALL_HALF_THICKNESS;

    private PortalPeekContact() {}

    public record Hit(PortalEntity portal, double time, Vec3 side, boolean wall) {}

    public record Lens(double fov, double aspect) {
        public static final Lens STANDARD = new Lens(70, 16.0 / 9);

        public Lens {
            fov = Double.isFinite(fov) ? Math.max(1, Math.min(160, fov)) : 70;
            aspect = Double.isFinite(aspect) ? Math.max(.125, Math.min(8, aspect)) : 16.0 / 9;
        }
    }

    public static boolean walking(Player player) {
        return player.isAlive() && !player.isSpectator() && !player.isPassenger() && !player.isSwimming()
                && !player.isFallFlying() && !player.getAbilities().flying && !player.isSleeping();
    }

    public static Hit first(Player player, AABB start, Vec3 step, Vec3 controls, Vec3 look, Lens lens,
                            List<PortalEntity> nearby, UUID lockedExit) {
        return first(player, start, step, controls, look, lens, nearby, lockedExit, false);
    }

    static Hit first(Player player, AABB start, Vec3 step, Vec3 controls, Vec3 look, Lens lens,
                     List<PortalEntity> nearby, UUID lockedExit, boolean recheckFloor) {
        if (controls.lengthSqr() < EPSILON || step.lengthSqr() < EPSILON * EPSILON
                || step.dot(controls) <= EPSILON) return null;
        Hit earliest = null;
        Vec3 from = start.getCenter();
        Vec3 feet = new Vec3(from.x, start.minY, from.z);
        for (PortalEntity portal : nearby) {
            if (portal.isRemoved() || portal.getUUID().equals(lockedExit) || portal.isRescueEntranceFor(player)
                    || portal.phase() == PortalEntity.PHASE_CLOSING && !portal.hasClosingPassage()) continue;
            // 门在脚下展开时，潜行者可以从任意方向走出，哪怕第一步朝向门心。
            // 只排除从门内起步的水平移动，门外走入和下落仍由原接触判定处理。双端共用。
            if (Math.abs(step.y) <= EPSILON && portal.coversFloor(feet)) continue;
            Vec3 normal = Vec3.atLowerCornerOf(portal.normal().getNormal());
            double distance = from.subtract(portal.position()).dot(normal);
            Vec3 side = distance < 0 ? normal.scale(-1) : normal;
            double scale = portal.visualScale(0);
            boolean wall = portal.blocksMovement(player);
            double thickness = wall ? WALL : 0;
            double sideMotion = step.dot(side);
            double t = -1;
            if (!recheckFloor && sideMotion <= EPSILON
                    && (sideMotion < -EPSILON || !touching(portal, start, scale, wall))) {
                t = sweep(portal, scale, start, step, thickness);
                if (t < 0) t = sweep(portal, scale, start, step, thickness + CONTACT_TOLERANCE);
            }
            if (t < 0 && touchesFloorOnStep(portal, start, step, scale, side, wall)) {
                // A forming horizontal wall can lift the accepted move onto its top, or
                // expand over the start box. Keep the actual accepted endpoint in either case.
                t = 1;
                wall = wall || start.minY + step.y > portal.getY() + CONTACT_TOLERANCE;
            }
            if (t < 0 || earliest != null && earliest.time() <= t) continue;
            Vec3 eyes = from.add(0, player.getEyeHeight() - start.getYsize() * .5, 0);
            if (!visible(player, portal, scale, eyes, look, lens, start.move(step.scale(t)))) continue;
            earliest = new Hit(portal, t, side, wall);
        }
        return earliest;
    }

    private static boolean touchesFloorOnStep(PortalEntity portal, AABB start, Vec3 step, double scale,
                                              Vec3 side, boolean wall) {
        if (portal.normal() != Direction.UP || side.y < .5) return false;
        AABB end = start.move(step);
        double height = end.minY - portal.getY();
        boolean onWallTop = Math.abs(height - WALL) <= CONTACT_TOLERANCE;
        // Only the actual maximum thickness above a cold wall survives a readiness change.
        // A rise away from the top, such as a jump, is not an approach to the floor.
        if (step.y > EPSILON && !onWallTop) return false;
        Vec3 center = start.getCenter();
        Vec3 aperture = portal.apertureCenter(0);
        double reach = (aperture.x - center.x) * step.x + (aperture.z - center.z) * step.z;
        return reach > EPSILON && touching(portal, end, scale, wall || onWallTop);
    }

    private static double sweep(PortalEntity portal, double scale, AABB start, Vec3 step, double thickness) {
        Vec3 center = start.getCenter();
        return PortalFootprint.sweep(portal.normal(), portal.apertureCenter(0), scale, center, center.add(step),
                start.getXsize() * .5, start.getYsize() * .5, start.getZsize() * .5, thickness);
    }

    public static boolean touching(PortalEntity portal, AABB box, double scale, boolean wall) {
        return touching(portal, portal.apertureCenter(0), box, scale, wall);
    }

    static boolean touching(PortalEntity portal, Vec3 center, AABB box, double scale, boolean wall) {
        return PortalFootprint.intersects(portal.normal(), center, scale, box, (wall ? WALL : 0) + CONTACT_TOLERANCE);
    }

    static boolean visible(Player player, PortalEntity portal, double scale, Vec3 eyes, Vec3 look, Lens lens, AABB contact) {
        return visiblePoint(player, portal, scale, eyes, look, lens, contact) != null;
    }

    static Vec3 visiblePoint(Player player, PortalEntity portal, double scale, Vec3 eyes, Vec3 look, Lens lens, AABB contact) {
        if (scale <= 0) return null;
        Vec3 center = portal.apertureCenter(0);
        Direction.Axis axis = portal.normal().getAxis();
        Vec3 u = axis == Direction.Axis.X ? new Vec3(0, 0, 1) : new Vec3(1, 0, 0);
        Vec3 v = axis == Direction.Axis.Y ? new Vec3(0, 0, 1) : new Vec3(0, 1, 0);
        Vec3 closest = PortalFootprint.nearestPoint(portal.normal(), center, scale, contact.getCenter());
        Vec3 right = look.cross(new Vec3(0, 1, 0)).normalize();
        if (right.lengthSqr() < .5) right = Vec3.directionFromRotation(0, player.getYRot() - 90);
        Vec3 up = right.cross(look).normalize();
        double vertical = Math.tan(Math.toRadians(lens.fov() * .5));
        double horizontal = vertical * lens.aspect();
        Vec3[] planes = {look, look.scale(horizontal).add(right), look.scale(horizontal).subtract(right),
                look.scale(vertical).add(up), look.scale(vertical).subtract(up)};
        if (inFrustum(eyes, planes, closest) && canSee(player, eyes, closest)) return closest;
        if (inFrustum(eyes, planes, center) && canSee(player, eyes, center)) return center;

        // Clip the pixel rows to the actual viewport. A narrow edge can fall between any fixed
        // sample grid. Rays start inside this clipped face, so a transparent corner never qualifies.
        for (var band : PortalFootprint.faceBands()) {
            Vec3 bottom = center.add(v.scale(band.bottom() * scale));
            Vec3 top = center.add(v.scale(band.top() * scale));
            Vec3 left = u.scale(band.left() * scale), rightEdge = u.scale(band.right() * scale);
            List<Vec3> visible = List.of(bottom.add(left), bottom.add(rightEdge), top.add(rightEdge), top.add(left));
            for (Vec3 plane : planes) {
                visible = clip(visible, eyes, plane);
                if (visible.size() < 3) break;
            }
            if (visible.size() < 3) continue;
            Vec3 middle = Vec3.ZERO;
            for (Vec3 point : visible) middle = middle.add(point);
            middle = middle.scale(1.0 / visible.size());
            if (canSee(player, eyes, middle)) return middle;
            for (Vec3 point : visible) {
                Vec3 sample = point.lerp(middle, .25);
                if (canSee(player, eyes, sample)) return sample;
            }
        }
        return null;
    }

    private static boolean inFrustum(Vec3 eyes, Vec3[] planes, Vec3 point) {
        for (Vec3 plane : planes) if (point.subtract(eyes).dot(plane) <= EPSILON) return false;
        return true;
    }

    private static List<Vec3> clip(List<Vec3> points, Vec3 eyes, Vec3 plane) {
        List<Vec3> visible = new ArrayList<>(points.size() + 1);
        Vec3 prior = points.get(points.size() - 1);
        double priorDistance = prior.subtract(eyes).dot(plane) - EPSILON;
        for (Vec3 point : points) {
            double distance = point.subtract(eyes).dot(plane) - EPSILON;
            if (distance >= 0 != priorDistance >= 0)
                visible.add(prior.lerp(point, priorDistance / (priorDistance - distance)));
            if (distance >= 0) visible.add(point);
            prior = point;
            priorDistance = distance;
        }
        return visible;
    }

    static boolean canSee(Player player, Vec3 eyes, Vec3 pixel) {
        Vec3 ray = pixel.subtract(eyes);
        double length = ray.length();
        if (length <= EPSILON || length > 32) return false;
        // Step only through available blocks. Collision (rather than outline) permits open gaps and
        // ignores the decorative outline of a portal. Terminate just in front of the portal plane.
        Vec3 end = pixel.lerp(eyes, Math.min(.25, .005 / length));
        ClipContext clip = new ClipContext(eyes, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player);
        return BlockGetter.traverseBlocks(eyes, end, clip, (context, block) -> {
            var level = player.level();
            if (!level.hasChunkAt(block)) return false;
            var shape = context.getBlockShape(level.getBlockState(block), level, block);
            return shape.clip(eyes, end, block) == null ? null : false;
        }, context -> true);
    }

    public static Vec3 controls(int keys, float yaw) {
        int forward = ((keys & PortalPeek.FORWARD) == 0 ? 0 : 1) - ((keys & PortalPeek.BACK) == 0 ? 0 : 1);
        int left = ((keys & PortalPeek.LEFT) == 0 ? 0 : 1) - ((keys & PortalPeek.RIGHT) == 0 ? 0 : 1);
        Vec3 ahead = Vec3.directionFromRotation(0, yaw);
        return ahead.scale(forward).add(ahead.cross(new Vec3(0, 1, 0)).scale(-left));
    }

    public static Vec3 approachControls(int keys, float yaw) {
        if ((keys & (PortalPeek.FORWARD | PortalPeek.LEFT | PortalPeek.RIGHT | PortalPeek.JUMP)) == 0) return Vec3.ZERO;
        Vec3 horizontal = controls(keys, yaw);
        return (keys & PortalPeek.JUMP) != 0 ? horizontal.add(0, 1, 0) : horizontal;
    }

    public static Vec3 contactPoint(PortalEntity portal, AABB body, double scale) {
        return contactPoint(portal, portal.apertureCenter(0), body, scale);
    }

    static Vec3 contactPoint(PortalEntity portal, Vec3 center, AABB body, double scale) {
        return PortalFootprint.nearestPoint(portal.normal(), center, scale, body.getCenter());
    }
}
