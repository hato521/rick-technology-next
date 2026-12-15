package cn.zzydd.mcmod.rick_technology.portal;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Read-only standing-player terrain preview for a single server-thread placement query.
 * Supply a bounded, already loaded view. Never retain it after the request. An extension may
 * exclude a medium (e.g. lava), but cannot waive a solid collision. No entities, tickets or
 * events are involved. Live traversal still owns contact, velocity, borders and final fit.
 */
public final class PortalExitSpace {
    public enum Fit { BLOCKED, OPEN, SUPPORTED }
    public enum Opening { SOLID_ROW, CLOSED, POSSIBLE }

    /** Optional proof from a loaded view. False / no implementation always uses the full sweep.
     * True means no collision shape in these inclusive bounds extends outside its own cell. */
    public interface LocalShapes extends BlockGetter {
        boolean shapesStayInCells(int minX, int minY, int minZ, int maxX, int maxY, int maxZ);
    }
    private static final Map<Direction, List<AABB>> OFFSETS = new EnumMap<>(Direction.class);
    private static final Map<Direction, AABB> ABOVE = new EnumMap<>(Direction.class);
    static {
        for (Direction d : Direction.values()) {
            var boxes = PortalTeleportService.standingOffsets(d);
            OFFSETS.put(d, boxes);
            if (d.getAxis().isVertical()) continue;
            // If the entire nominal row is solid, the only reachable fallback is above it.
            // Derive a witness from the actual grid, never invent a more permissive offset.
            for (AABB box : boxes) {
                if (box.minY > -.5 && box.maxY < 1.5) {
                    ABOVE.put(d, box);
                    break;
                }
            }
        }
    }

    /** Extensions can initialize the shared, terrain-independent grid at server start.
     * The count includes both exit sides. This never opens a level or samples a block. */
    public static int standingCandidateCount(Direction normal) {
        return OFFSETS.get(normal).size();
    }

    private final BlockGetter terrain;
    private final Predicate<BlockState> excluded;
    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    private ExitVolume volume;
    private int planeX, planeZ, closedPlaneY = Integer.MIN_VALUE;

    public PortalExitSpace(BlockGetter terrain, Predicate<BlockState> excluded) {
        this.terrain = terrain;
        this.excluded = excluded;
    }

    /** A necessary condition shared with transmission readiness. A crack alone cannot prove fit. */
    public boolean mayFit(PortalPlacementService.Placement placement) {
        return opening(placement, 0) == Opening.POSSIBLE;
    }

    /** Test a vertical translation without allocating a placement for every solid row. */
    public Opening opening(PortalPlacementService.Placement placement, int rise) {
        Vec3 center = placement.center();
        Direction normal = placement.normal();
        if (normal == Direction.UP) {
            // At the next floor candidate the same nine cells are usually the lower face.
            // Remember only a fully blocked upper plane, for this single loaded view.
            int x = Mth.floor(center.x), z = Mth.floor(center.z);
            int upper = Mth.floor(center.y + rise + PortalTeleportService.OPENING_DISTANCE), lower = Mth.floor(center.y + rise - PortalTeleportService.OPENING_DISTANCE);
            if (PortalTeleportService.planeOpen(terrain, normal, cursor, x, upper, z)) return Opening.POSSIBLE;
            boolean known = planeX == x && planeZ == z && closedPlaneY == lower;
            planeX = x;
            planeZ = z;
            closedPlaneY = upper;
            if (known) return Opening.CLOSED;
            return PortalTeleportService.planeOpen(terrain, normal, cursor, x, lower, z)
                    ? Opening.POSSIBLE : Opening.CLOSED;
        }
        if (!normal.getAxis().isVertical() && centered(center.x) && centered(center.y) && centered(center.z)) {
            int x = Mth.floor(center.x), y = Mth.floor(center.y + rise), z = Mth.floor(center.z);
            int dx = normal.getStepX(), dz = normal.getStepZ();
            if (solidRow(x, y, z, dz, dx)) return Opening.SOLID_ROW;
            if (solidRow(x+dx, y, z+dz, dz, dx)
                    && solidRow(x-dx, y, z-dz, dz, dx)) return Opening.CLOSED;
        }
        return PortalTeleportService.hasAnyExitSpace(terrain, center, normal, rise, cursor)
                ? Opening.POSSIBLE : Opening.CLOSED;
    }

    private static boolean centered(double coordinate) {
        return coordinate - Math.floor(coordinate) == .5;
    }

    // Every fallback at a centred wall door intersects at least one cell of this three-wide band.
    private boolean solidRow(int x, int y, int z, int dx, int dz) {
        for (int i = -1; i <= 1; i++) {
            cursor.set(x + i * dx, y, z + i * dz);
            if (!terrain.getBlockState(cursor).isCollisionShapeFullBlock(terrain, cursor)) return false;
        }
        return true;
    }

    public Fit standing(PortalPlacementService.Placement placement, int nominalY, int minimum, int ceiling) {
        return standing(placement, nominalY, minimum, ceiling, true);
    }

    /** False lets a caller accept the first proven opening without ranking its footing. */
    public Fit standing(PortalPlacementService.Placement placement, int nominalY, int minimum, int ceiling,
                        boolean preferSupport) {
        var offsets = OFFSETS.get(placement.normal());
        Vec3 origin = placement.center();
        // Once a full grid was needed, subsequent rows reuse its layers rather than re-reading the centre.
        if (volume == null && nominalY >= minimum && nominalY < ceiling && terrain instanceof LocalShapes view) {
            int x = Mth.floor(origin.x), y = Mth.floor(origin.y), z = Mth.floor(origin.z);
            if (view.shapesStayInCells(x-2, y-4, z-2, x+2, y+3, z+2)) {
                var normal = placement.normal();
                // The original coordinate takes precedence over support. A real upper
                // grid sample clears top slabs and open trapdoors when there is headroom.
                if (!preferSupport && !normal.getAxis().isVertical()
                        && (clear(ABOVE.get(normal), origin, minimum, ceiling)
                        || clear(ABOVE.get(normal.getOpposite()), origin, minimum, ceiling))) return Fit.OPEN;
                Fit fit = simple(origin, offsets.get(0), normal, nominalY, ceiling, preferSupport);
                if (fit != null) return fit;
            }
        }
        if (volume == null) volume = new ExitVolume(terrain, excluded);
        return volume.test(placement, offsets, nominalY, minimum, ceiling, preferSupport);
    }

    private boolean clear(AABB box, Vec3 origin, int minimum, int ceiling) {
        if (box == null || origin.y+box.minY < minimum || origin.y+box.minY >= ceiling) return false;
        return clear(Mth.floor(origin.x+box.minX), Mth.ceil(origin.x+box.maxX)-1,
                Mth.floor(origin.z+box.minZ), Mth.ceil(origin.z+box.maxZ)-1,
                Mth.floor(origin.y+box.minY), Mth.ceil(origin.y+box.maxY));
    }

    private boolean clear(int fromX, int toX, int fromZ, int toZ, int y, int top) {
        for (int x = fromX; x <= toX; x++) for (int z = fromZ; z <= toZ; z++) {
            for (int j = y; j < top; j++) {
                var state = terrain.getBlockState(cursor.set(x, j, z));
                if (!state.isAir() && (excluded.test(state)
                        || !state.getCollisionShape(terrain, cursor).isEmpty())) return false;
            }
        }
        return true;
    }

    /** Prove one actual central landing. Never reject here. A more complicated surface,
     * protruding neighbor or need to rank other exits requires the full grid. */
    private Fit simple(Vec3 origin, AABB offset, Direction facing, int y, int ceiling, boolean preferSupport) {
        boolean wall = !facing.getAxis().isVertical();
        boolean raised = wall && origin.y == y + 1.5 && centered(origin.x) && centered(origin.z)
                && solidRow(Mth.floor(origin.x), y, Mth.floor(origin.z), facing.getStepZ(), facing.getStepX());
        if (raised) {
            offset = ABOVE.get(facing);
            if (offset == null || origin.y + offset.minY >= ceiling) return null;
            y++;
        }
        double feet = offset.minY + origin.y;
        if (feet < y || feet >= y + 1 || (!wall && feet - y >= .625)) return null;
        int fromX = Mth.floor(origin.x + offset.minX), toX = Mth.ceil(origin.x + offset.maxX) - 1;
        int fromZ = Mth.floor(origin.z + offset.minZ), toZ = Mth.ceil(origin.z + offset.maxZ) - 1;
        boolean supported = false;
        ArrayList<VoxelShape> steps = null;
        double highest = y;
        for (int x = fromX; x <= toX; x++) for (int z = fromZ; z <= toZ; z++) {
            var below = terrain.getBlockState(cursor.set(x, y - 1, z));
            if (!below.isAir()) {
                if (below.hasLargeCollisionShape()) return null;
                if (below.isCollisionShapeFullBlock(terrain, cursor)) supported = true;
                else if (!below.getCollisionShape(terrain, cursor).isEmpty()) return null;
            }
            var base = terrain.getBlockState(cursor.set(x, y, z));
            if (base.isAir()) continue;
            if (base.hasLargeCollisionShape() || excluded.test(base)) return null;
            var shape = base.getCollisionShape(terrain, cursor);
            if (shape.isEmpty()) continue;
            double top = shape.max(Direction.Axis.Y);
            if (!wall || raised || top > .6F) return null;
            if (steps == null) steps = new ArrayList<>(2);
            steps.add(shape.move(x, y, z));
            highest = Math.max(highest, y + top);
        }
        if (steps != null) {
            // A thin surface must really catch the moving player, not just exist somewhere
            // in the same cell. Keep a 3/16 trapdoor under a two-block roof walkable.
            double step = .6F;
            var body = offset.move(origin).move(0, y-feet+step, 0);
            double down = PortalTeleportService.walkingDrop(body, step, steps);
            if (!Double.isFinite(down) || body.minY + down < highest) return null;
            supported = true;
            feet = body.minY + down;
        } else if (supported && wall && !raised) {
            feet = y;
        }
        if (!supported && preferSupport) return null;
        int top = Mth.ceil(feet + (offset.maxY - offset.minY));
        if (!clear(fromX, toX, fromZ, toZ, y+1, top)) return null;
        // Support above the nominal layer does not stop a search for a floor-aligned door.
        return supported && !raised ? Fit.SUPPORTED : Fit.OPEN;
    }
}
