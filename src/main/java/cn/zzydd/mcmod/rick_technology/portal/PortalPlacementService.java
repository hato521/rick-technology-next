package cn.zzydd.mcmod.rick_technology.portal;

import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

public final class PortalPlacementService {
    public static Placement source(ServerPlayer player, int sourcePortalDistance) {
        Vec3 eye = player.getEyePosition();
        Vec3 view = player.getViewVector(1.0F);
        Vec3 selectionEnd = eye.add(view.scale(5.0));
        BlockHitResult hit = ((ServerLevel) player.level()).clip(new ClipContext(
                eye, selectionEnd, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        if (hit.getType() == HitResult.Type.BLOCK) {
            Direction normal = hit.getDirection();
            Vec3 center = Vec3.atCenterOf(hit.getBlockPos()).add(Vec3.atLowerCornerOf(normal.getNormal()).scale(0.53));
            return new Placement(center, normal);
        }
        Direction normal = Direction.getNearest(-view.x, -view.y, -view.z);
        double distance = Mth.clamp(sourcePortalDistance,
                PortalGunData.minSourcePortalDistance(), PortalGunData.maxSourcePortalDistance());
        return new Placement(eye.add(view.scale(distance)), normal);
    }

    public static Placement terminal(ServerPlayer player, PortalGunData.Target target) {
        if (target.horizontal()) {
            return new Placement(new Vec3(target.x() + 0.5, target.y() + 0.035, target.z() + 0.5), Direction.UP);
        }
        Direction normal = player.getDirection().getOpposite();
        return new Placement(new Vec3(target.x() + 0.5, target.y() + 1.5, target.z() + 0.5), normal);
    }

    /**
     * Try the same 0.03 face gap as a wall hit, inside the original target cell. An extension
     * must still check the proposed exit. Both the preparation and the real ticket footprints
     * must stay identical because tickets will be released using the final position.
     */
    public static Placement atInnerWall(Placement original) {
        Vec3 center = original.center();
        Direction normal = original.normal();
        if (normal.getAxis().isVertical() || center.x - Math.floor(center.x) != .5
                || center.z - Math.floor(center.z) != .5) return original;
        Vec3 axis = Vec3.atLowerCornerOf(normal.getNormal());
        for (int side : new int[]{-1, 1}) {
            Placement shifted = new Placement(center.add(axis.scale(side * .47)), normal);
            if (PortalEntity.sameTicketChunks(original, shifted)
                    && PortalPlacementRules.requiredChunks(original).equals(PortalPlacementRules.requiredChunks(shifted))) {
                return shifted;
            }
        }
        return original;
    }

    public record Placement(Vec3 center, Direction normal) {
    }

    private PortalPlacementService() {
    }
}