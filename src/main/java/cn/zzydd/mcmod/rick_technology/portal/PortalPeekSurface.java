package cn.zzydd.mcmod.rick_technology.portal;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/** World-space geometry shared by the exit hitbox, eye and local patch of portal fluid. */
public final class PortalPeekSurface {
    public static final double EXIT_STROKE = 1.5 / 16.0;
    public static final double CLEARANCE = 1.0 / 128.0;
    public static final double ENTRY_STROKE = 1.5 / 16.0;
    public static final int EXTEND_TICKS = 3;

    private PortalPeekSurface() {}

    public static double stroke(float progress) {
        double t = Mth.clamp(progress, 0F, 1F);
        return EXIT_STROKE * t * t * (3.0 - 2.0 * t);
    }

    /** A shoulder or foot can touch the last opaque texel while the projected eye is already
     * outside the disc. Keep interior offsets exact and seat an edge observation on the nearest
     * available strip of liquid. A shrinking guarded aperture follows the head independently. */
    static Vec3 attachmentPoint(PortalEntity target, Vec3 projected) {
        return PortalFootprint.nearestPoint(target.normal(), target.position(),
                1 - 1.0 / 16.0 / PortalFootprint.RADIUS, projected);
    }

    /** Project the upright, yaw/pitch-rotated head onto any unit axis. The skull, hat layer
     * and standard outer helmet use 4, 4.5 and 5 model pixels respectively from their centre. */
    public static double rearExtent(ServerPlayer player, Vec3 look, Vec3 axis) {
        return rearExtent(headHalfWidth(player.getItemBySlot(EquipmentSlot.HEAD),
                player.isModelPartShown(PlayerModelPart.HAT)), look, axis);
    }

    public static double headHalfWidth(ItemStack headItem, boolean showsHat) {
        return !headItem.isEmpty() ? 5.0 / 16.0 : showsHat ? 4.5 / 16.0 : .25;
    }

    public static double rearExtent(double half, Vec3 look, Vec3 axis) {
        Vec3 right = new Vec3(look.z, 0, -look.x);
        right = right.lengthSqr() > 1e-10 ? right.normalize() : new Vec3(1, 0, 0);
        Vec3 up = look.cross(right);
        return Math.max(.25, half * (Math.abs(axis.dot(right)) + Math.abs(axis.dot(up)) + Math.abs(axis.dot(look))));
    }
}
