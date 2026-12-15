package cn.zzydd.mcmod.rick_technology.portal;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.List;

/** Called from Entity.collide on both sides, before vanilla resolves step height and sliding. */
public final class PortalWallCollision {
    private PortalWallCollision() {}

    public static List<VoxelShape> withPortalWalls(List<VoxelShape> vanilla, Entity mover, Vec3 movement) {
        if (movement.lengthSqr() == 0 || mover.isSpectator() || mover.isPassenger() || mover instanceof PortalEntity)
            return vanilla;
        if (mover.level() instanceof ServerLevel level) {
            if (!PortalPairService.hasLoadedPortals(level)) return vanilla;
        } else if (!(mover instanceof Player player && player.isLocalPlayer())
                && !(mover.getControllingPassenger() instanceof Player driver && driver.isLocalPlayer())) {
            return vanilla;
        }
        AABB body = mover.getBoundingBox();
        AABB sweep = body.expandTowards(movement);
        // Vanilla also tries stepping upwards. Include bands inside that candidate movement.
        AABB search = mover.maxUpStep() > 0 ? sweep.expandTowards(0, mover.maxUpStep(), 0) : sweep;
        List<VoxelShape> walls = null;
        for (var portal : mover.level().getEntitiesOfClass(PortalEntity.class, search.inflate(.6))) {
            if (!portal.blocksMovement(mover)) continue;
            if (walls == null) walls = new ArrayList<>(vanilla);
            PortalFootprint.addWallShapes(walls, portal.normal(), portal.apertureCenter(0), portal.visualScale(0), body, search);
        }
        return walls == null ? vanilla : walls;
    }
}
