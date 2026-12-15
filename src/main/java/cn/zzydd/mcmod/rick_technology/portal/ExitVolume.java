package cn.zzydd.mcmod.rick_technology.portal;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import static cn.zzydd.mcmod.rick_technology.portal.PortalExitSpace.Fit;

/** The original 5 x 5 x 8 exit neighborhood, rolled one layer at a time within a single shot.
 * Full blocks and forbidden media only need a bit per cell. Only non-cubes need real boxes. */
final class ExitVolume {
    private static final int WIDTH = 5, DEPTH = 8;
    private final BlockGetter terrain;
    private final Predicate<BlockState> excluded;
    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    private final int[] height = new int[DEPTH], solid = new int[DEPTH], blocked = new int[DEPTH];
    private int left, back, bottom;
    private boolean initialized;
    private ArrayList<Part> parts;
    private double lowestPart, highestPart;

    // Shape coordinates are local. Repeated slabs, stairs and fences often share one
    // immutable shape. Reuse its decomposition only within this request.
    private record Part(int x, int y, int z, VoxelShape shape, List<AABB> boxes) {}
    private VoxelShape previousShape;
    private List<AABB> previousBoxes;

    ExitVolume(BlockGetter terrain, Predicate<BlockState> excluded) {
        this.terrain = terrain;
        this.excluded = excluded;
    }

    private void prepare(Vec3 origin) {
        int x = Mth.floor(origin.x)-2, z = Mth.floor(origin.z)-2;
        bottom = Mth.floor(origin.y)-4;
        boolean reuse = initialized && left == x && back == z;
        left = x;
        back = z;
        if (parts != null) {
            for (int i = parts.size()-1; i >= 0; i--) {
                int y = parts.get(i).y;
                if (!reuse || y < bottom || y >= bottom+DEPTH) parts.remove(i);
            }
        }
        for (int y = bottom; y < bottom+DEPTH; y++) {
            int slot = y & (DEPTH-1);
            if (reuse && height[slot] == y) continue;
            height[slot] = y;
            int cubes = 0, hazards = 0, bit = 1;
            for (int k = z; k < z+WIDTH; k++) for (int i = x; i < x+WIDTH; i++, bit <<= 1) {
                var state = terrain.getBlockState(cursor.set(i,y,k));
                if (state.isAir()) continue;
                if (excluded.test(state)) hazards |= bit;
                var shape = state.getCollisionShape(terrain, cursor);
                if (shape == Shapes.block()) cubes |= bit;
                else if (!shape.isEmpty()) {
                    if (parts == null) parts = new ArrayList<>();
                    if (shape != previousShape) {
                        previousShape = shape;
                        previousBoxes = shape.toAabbs();
                    }
                    parts.add(new Part(i,y,k,shape,previousBoxes));
                }
            }
            solid[slot] = cubes;
            blocked[slot] = cubes | hazards;
        }
        // A horizontal exit may have hundreds of body and sole tests, all above a thin
        // trapdoor or below a ledge. Recompute the span after eviction, not per test.
        lowestPart = Double.POSITIVE_INFINITY;
        highestPart = Double.NEGATIVE_INFINITY;
        if (parts != null) {
            for (int i = 0; i < parts.size(); i++) {
                var part = parts.get(i);
                lowestPart = Math.min(lowestPart, part.y + part.shape.min(Direction.Axis.Y));
                highestPart = Math.max(highestPart, part.y + part.shape.max(Direction.Axis.Y));
            }
        }
        initialized = true;
    }

    Fit test(PortalPlacementService.Placement placement, List<AABB> offsets, int y, int minimum, int ceiling,
             boolean preferSupport) {
        Vec3 origin = placement.center();
        prepare(origin);
        if (!placement.normal().getAxis().isVertical() && y >= minimum && y < ceiling) {
            if (walking(origin, offsets.get(0), y) || walking(origin, offsets.get(offsets.size()/2), y))
                return Fit.SUPPORTED;
        }
        boolean open = false;
        for (int i = 0; i < offsets.size(); i++) {
            AABB box = offsets.get(i);
            double feet = box.minY + origin.y;
            if (feet < minimum || feet >= ceiling) continue;
            int cells = footprint(box, origin);
            if (intersects(blocked, cells, feet, box.maxY + origin.y)
                    || touchesPart(box, origin, feet, box.maxY + origin.y, Double.POSITIVE_INFINITY)) continue;
            open = true;
            if (!preferSupport) return Fit.OPEN;
            if (feet < y-.65 || feet > y+1) continue;
            // Full cubes with their upper face at or above y+1 cannot support this nominal level.
            if (intersects(solid, cells, feet-.625, Math.min(feet, y))
                    || touchesPart(box, origin, feet-.625, feet, y+1)) return Fit.SUPPORTED;
        }
        return open ? Fit.OPEN : Fit.BLOCKED;
    }

    /** A single 25-bit mask in row-major order covers every full block touched by the box. */
    private int footprint(AABB box, Vec3 origin) {
        int x0 = Math.max(0, Mth.floor(box.minX + origin.x) - left);
        int x1 = Math.min(WIDTH, Mth.ceil(box.maxX + origin.x) - left);
        int z0 = Math.max(0, Mth.floor(box.minZ + origin.z) - back);
        int z1 = Math.min(WIDTH, Mth.ceil(box.maxZ + origin.z) - back);
        int row = (1 << x1) - (1 << x0);
        int cells = 0;
        for (int z = z0; z < z1; z++) cells |= row << (z * WIDTH);
        return cells;
    }

    private boolean intersects(int[] layers, int cells, double from, double to) {
        int end = Math.min(bottom+DEPTH, Mth.ceil(to));
        for (int j = Math.max(bottom, Mth.floor(from)); j < end; j++)
            if ((layers[j & (DEPTH-1)] & cells) != 0) return true;
        return false;
    }

    private boolean touchesPart(AABB box, Vec3 origin, double from, double to, double topLimit) {
        if (from >= highestPart || to <= lowestPart || topLimit <= lowestPart) return false;
        for (int i = 0; i < parts.size(); i++) {
            var cell = parts.get(i);
            for (int j = 0; j < cell.boxes.size(); j++) {
                AABB part = cell.boxes.get(j);
                if (part.maxY+cell.y < topLimit && part.maxY+cell.y > from && part.minY+cell.y < to
                        && part.maxX+cell.x > box.minX+origin.x && part.minX+cell.x < box.maxX+origin.x
                        && part.maxZ+cell.z > box.minZ+origin.z && part.minZ+cell.z < box.maxZ+origin.z) return true;
            }
        }
        return false;
    }

    private boolean walking(Vec3 origin, AABB box, int y) {
        int cells = footprint(box, origin);
        int support = solid[(y-1) & (DEPTH-1)] & cells;
        double step = .6F;
        double bodyHeight = box.getYsize();
        if (highestPart <= y-step || lowestPart >= y+step+bodyHeight) {
            // The +/-0.6 step can reach just one integral top face. Partial surfaces below
            // use the native walking sweep, including the tight gap over a 3/16 trapdoor.
            return support != 0 && !intersects(blocked, cells, y, y + bodyHeight);
        }
        AABB body = box.move(origin);
        AABB raised = body.move(0, y-body.minY+step, 0);
        var surfaces = new ArrayList<VoxelShape>();
        if (support != 0) {
            int index = Integer.numberOfTrailingZeros(support);
            surfaces.add(Shapes.block().move(left+index%WIDTH, y-1, back+index/WIDTH));
        }
        for (int i = 0; i < parts.size(); i++) {
            var cell = parts.get(i);
            var shape = cell.shape;
            if (shape.max(Direction.Axis.Y)+cell.y < y-step || shape.min(Direction.Axis.Y)+cell.y > y+step
                    || shape.min(Direction.Axis.X)+cell.x >= body.maxX || shape.max(Direction.Axis.X)+cell.x <= body.minX
                    || shape.min(Direction.Axis.Z)+cell.z >= body.maxZ || shape.max(Direction.Axis.Z)+cell.z <= body.minZ) continue;
            surfaces.add(shape.move(cell.x, cell.y, cell.z));
        }
        double down = PortalTeleportService.walkingDrop(raised, step, surfaces);
        if (!Double.isFinite(down)) return false;
        double feet = raised.minY + down, top = raised.maxY + down;
        return !intersects(blocked, cells, feet, top)
                && !touchesPart(box, origin, feet, top, Double.POSITIVE_INFINITY);
    }
}
