package cn.zzydd.mcmod.rick_technology.client.snapshot;

import cn.zzydd.mcmod.rick_technology.client.peek.PortalPeekClient;
import cn.zzydd.mcmod.rick_technology.mixin.SnapshotChunkInfoAccess;
import cn.zzydd.mcmod.rick_technology.mixin.SnapshotLevelAccess;
import cn.zzydd.mcmod.rick_technology.mixin.SnapshotViewAccess;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.chunk.ChunkRenderDispatcher.CompiledChunk;
import net.minecraft.client.renderer.chunk.ChunkRenderDispatcher.RenderChunk;
import net.minecraft.client.renderer.chunk.RenderRegionCache;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/** One camera's bounded readiness probe. The incoming chunk, its GPU mesh and its presence in
 * the observer's visibility graph are three different milestones after a dimension change. */
final class SceneTerrain {
    private static final int MAX_BUILDS = 24;
    private static final long POLL = TimeUnit.MILLISECONDS.toNanos(40);
    private final Map<BlockPos, CompiledChunk> submitted = new HashMap<>();
    private final Set<BlockPos> surfaces = new HashSet<>();
    private long nextCheck;
    private int checks, pending, missing, buildsThisFrame;
    private int visibilityPasses;
    private String waiting = "world";

    void checkNextFrame() { nextCheck=0; }

    // Per exposure, after columns and lighting are ready. Give the asynchronous section
    // graph a few chances to see this frustum, then only poll until the normal timeout.
    boolean requestVisibilityPass() {
        if (visibilityPasses >= 4) return false;
        visibilityPasses++;
        return true;
    }

    boolean available(Minecraft mc, SceneCapture.View view) {
        long now = System.nanoTime();
        if (now < nextCheck) return false;
        nextCheck = now + POLL; // Throttle retries only. A ready scene is accepted on its first frame.
        checks++;
        BlockPos eye = BlockPos.containing(view.eye());
        waiting = "columns";
        if (!surrounded(mc.level, eye)) return false;
        waiting = "light";
        return mc.level.isLightUpdateQueueEmpty();
    }

    private static boolean surrounded(ClientLevel level, BlockPos pos) {
        int cx = pos.getX() >> 4, cz = pos.getZ() >> 4;
        for (int x = cx - 1; x <= cx + 1; x++) for (int z = cz - 1; z <= cz + 1; z++)
            if (level.getChunkSource().getChunkNow(x, z) == null) return false;
        return true;
    }

    boolean ready(Minecraft mc, Camera camera, List<?> visible) {
        var eye = camera.getBlockPosition();
        pending = missing = buildsThisFrame = 0;
        surfaces.clear();
        sample(mc, camera);
        waiting = "geometry";
        if (visible == null) {
            // Embeddium/Rubidium use a separate section graph keyed by absolute XYZ coordinates.
            for (BlockPos pos : surfaces) if (!mc.levelRenderer.isChunkCompiled(pos)) pending++;
            return pending == 0;
        }

        // Preparing the eye mesh alone is insufficient: at Y=64 the trunk can be in section 4,
        // the ground in 3, and all four neighboring columns can appear in the same photograph.
        var area = (SnapshotViewAccess)((SnapshotLevelAccess)mc.levelRenderer).rick$photoArea();
        if (area == null) return false;
        var needed = new HashSet<>(surfaces);
        for (Object info : visible) {
            var mesh = ((SnapshotChunkInfoAccess)info).rick$photoMesh();
            var origin = mesh.getOrigin();
            needed.remove(origin);
            if (!near(eye, origin) && !surfaces.contains(origin)) continue;
            if (!PortalPeekClient.snapshotInterior(origin.getX() >> 4, origin.getZ() >> 4)) continue;
            var column = mc.level.getChunkSource().getChunkNow(origin.getX() >> 4, origin.getZ() >> 4);
            if (column == null || mc.level.isOutsideBuildHeight(origin)) continue;
            if (column.getSection(mc.level.getSectionIndex(origin.getY())).hasOnlyAir()) continue;
            check(mc, mesh);
        }
        // A graph in transition may not yet contain a known visible surface. Even a successfully
        // uploaded slot would not be drawn until the graph actually references it.
        missing = needed.size();
        for (BlockPos pos : needed) {
            var mesh = area.rick$photoSection(pos);
            // The vanilla ring reuses slots after recentering. Compare the complete block origin,
            // not SectionPos.asLong, which truncates some extreme BTC coordinates.
            if (mesh != null && mesh.getOrigin().equals(pos)) check(mc, mesh);
        }
        return pending == 0 && missing == 0;
    }

    private static boolean near(BlockPos eye, BlockPos origin) {
        return Math.abs((eye.getX() >> 4) - (origin.getX() >> 4)) <= 1
                && Math.abs((eye.getZ() >> 4) - (origin.getZ() >> 4)) <= 1
                && Math.abs((eye.getY() >> 4) - (origin.getY() >> 4)) <= 1;
    }

    private void check(Minecraft mc, RenderChunk mesh) {
        BlockPos origin = mesh.getOrigin();
        var compiled = mesh.getCompiledChunk();
        boolean unbuilt = compiled == CompiledChunk.UNCOMPILED || submitted.get(origin) == compiled;
        if (!mesh.isDirty() && !unbuilt && (!surfaces.contains(origin) || !compiled.hasNoRenderableLayers())) return;
        pending++;
        // The player can turn before a cold destination is ready. Offer a few missed sections to
        // the normal async dispatcher. Never cancel work already in flight or force any chunk load.
        if (!mesh.isDirty() || submitted.size() >= MAX_BUILDS || submitted.containsKey(origin)
                || buildsThisFrame >= 3 || !surrounded(mc.level, origin)
                || !mc.level.getLightEngine().lightOnInSection(SectionPos.of(origin))) return;
        buildsThisFrame++;
        submitted.put(origin.immutable(), compiled);
        mesh.rebuildChunkAsync(mc.levelRenderer.getChunkRenderDispatcher(), new RenderRegionCache());
        mesh.setNotDirty();
    }

    private void sample(Minecraft mc, Camera camera) {
        // Probe the actual 16:9 view rather than testing the center ray or guessing from JPEG
        // brightness. Air and empty skies require no mesh. A real ceiling is not optional.
        Vec3 eye = camera.getPosition(), forward = new Vec3(camera.getLookVector());
        double tan = Math.tan(Math.toRadians(mc.options.fov().get() * .5));
        Vec3 left = new Vec3(camera.getLeftVector()).scale(tan * SceneCapture.WIDTH / SceneCapture.HEIGHT);
        Vec3 up = new Vec3(camera.getUpVector()).scale(tan);
        for (int y = -2; y <= 2; y++) for (int x = -3; x <= 3; x++) {
            Vec3 dir = forward.add(left.scale(x * .3)).add(up.scale(y * .45)).normalize();
            int range = x == 0 && y == 0 && camera.getXRot() == -90 ? 512 : 32;
            BlockGetter.traverseBlocks(eye, eye.add(dir.scale(range)), mc.level, this::block, level -> false);
        }
    }

    private Boolean block(ClientLevel level, BlockPos pos) {
        if (level.isOutsideBuildHeight(pos)) return null;
        if (!PortalPeekClient.snapshotInterior(pos.getX() >> 4, pos.getZ() >> 4)) return true;
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) return true;
        var state = chunk.getBlockState(pos);
        if (state.isAir()) return null;
        if (state.getRenderShape() == RenderShape.MODEL || !state.getFluidState().isEmpty())
            surfaces.add(new BlockPos(pos.getX() & ~15, pos.getY() & ~15, pos.getZ() & ~15));
        return state.isSolidRender(level, pos) ? Boolean.TRUE : null;
    }

    @Override public String toString() {
        return waiting + " checks=" + checks + " surfaces=" + surfaces.size() + " missing=" + missing
                + " pending=" + pending + " queued=" + submitted.size() + " visibilityPasses=" + visibilityPasses;
    }
}
