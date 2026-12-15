package cn.zzydd.mcmod.rick_technology.client.snapshot;

import cn.zzydd.mcmod.rick_technology.Diagnostics;
import cn.zzydd.mcmod.rick_technology.client.peek.PortalPeekClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Render requests belong to this connection. Only detached RGB pixels leave the client thread. */
public final class SceneCapture {
    static final int WIDTH = 512, HEIGHT = 288;
    private static final int MAX_BYTES = 192 * 1024;
    private static final long TIMEOUT = TimeUnit.SECONDS.toNanos(5);
    // Only actual arrivals share the initial chunk upload burst. Local saves and first
    // glimpses must keep their original instant, even when a different shot is waiting.
    private static final long ARRIVAL_DELAY = TimeUnit.MILLISECONDS.toNanos(600);
    private static final List<Job> jobs = new ArrayList<>();
    private static final ThreadPoolExecutor encoder = new ThreadPoolExecutor(0, 1, 15, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(4), task -> {
                Thread thread = new Thread(task, "Rick snapshot JPEG");
                thread.setDaemon(true);
                return thread;
            });
    private static Thread drawing;

    private SceneCapture() {}

    record View(ResourceLocation dimension, Vec3 eye, float yaw, float pitch, int fov) {}

    private static final class Job {
        final View view;
        final UUID peek;
        final UUID pair;
        boolean urgent;
        final long started = System.nanoTime();
        final List<Consumer<byte[]>> callbacks = new ArrayList<>();
        SceneReadback transfer;
        boolean exposed;
        final SceneTerrain terrain = new SceneTerrain();

        Job(View view, UUID peek, UUID pair) { this.view = view; this.peek = peek; this.pair = pair; }

        void finish(byte[] jpeg) {
            if (!jobs.remove(this)) return; // Cleared during logout while encoding.
            if (transfer != null) transfer.discard();
            for (var callback : callbacks) callback.accept(jpeg);
        }

        void poll(Minecraft mc) {
            if (transfer == null) return;
            try {
                int[] pixels = transfer.poll();
                if (pixels == null) return;
                transfer = null;
                encoder.execute(() -> {
                    byte[] data = encode(pixels);
                    mc.execute(() -> finish(data));
                });
            } catch (RuntimeException | LinkageError failure) {
                Diagnostics.warn("SNAPSHOT_READBACK_FAILED dimension={}", view.dimension(), failure);
                finish(null);
            }
        }
    }

    /** Save the actual camera placement (including a collision-clipped F5 view) at the click. */
    public static void current(Consumer<byte[]> jpeg) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || PortalPeekClient.showing()) {
            jpeg.accept(null);
            return;
        }
        var camera = mc.gameRenderer.getMainCamera();
        if (!camera.isInitialized() || camera.getEntity() != mc.player
                || camera.getPosition().distanceToSqr(mc.player.getEyePosition()) > 25) {
            at(mc.level.dimension().location(), mc.player.getEyePosition(), mc.player.getViewVector(1), jpeg);
            return;
        }
        enqueue(new View(mc.level.dimension().location(), camera.getPosition(),
                camera.getYRot(), camera.getXRot(), mc.options.fov().get()), null, null, jpeg);
    }

    /** The server fixes the outward direction once. No later player rotation or wall change is consulted. */
    public static void at(ResourceLocation dimension, Vec3 pos, Vec3 look, Consumer<byte[]> jpeg) {
        enqueueAt(null, null, dimension, pos, look, jpeg);
    }

    static void arrival(UUID pair, ResourceLocation dimension, Vec3 pos, Vec3 look, Consumer<byte[]> jpeg) {
        enqueueAt(null, pair, dimension, pos, look, jpeg);
    }

    /** An input callback cannot draw a world safely. Wake the matching arrival before the
     * close packet is sent and take the next drawable frame, retaining the original exit camera. */
    public static void closePressed(UUID pair) {
        for(int i=jobs.size()-1;i>=0;i--){
            Job job=jobs.get(i);
            if(job.exposed || job.pair==null || pair!=null && !pair.equals(job.pair))continue;
            job.urgent=true;
            job.terrain.checkNextFrame();
            Diagnostics.debug("SNAPSHOT_CLOSE_PRESS pair={} ageMs={}",job.pair,
                    TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-job.started));
            if(pair!=null){
                jobs.remove(i);
                jobs.add(0,job);
                break;
            }
        }
    }

    public static void peek(UUID session, ResourceLocation dimension, Vec3 pos, Vec3 look, Consumer<byte[]> jpeg) {
        if (session == null || !session.equals(PortalPeekClient.snapshotSession())) {
            jpeg.accept(null);
            return;
        }
        enqueueAt(session, null, dimension, pos, look, jpeg);
    }

    public static void endPeek(UUID session) {
        // Already-read pixels may still be encoding when a player withdraws. A waiting camera
        // must never run in a subsequent stream (even if the two dimensions have the same ID).
        for (Job job : List.copyOf(jobs))
            if (session.equals(job.peek) && !job.exposed) job.finish(null);
    }

    private static void enqueueAt(UUID peek, UUID pair, ResourceLocation dimension, Vec3 pos, Vec3 look, Consumer<byte[]> jpeg) {
        if (!Double.isFinite(pos.lengthSqr()) || !Double.isFinite(look.lengthSqr()) || look.lengthSqr() < 1e-8) {
            jpeg.accept(null);
            return;
        }
        float yaw = look.horizontalDistanceSqr() < 1e-8 ? 0 : (float)Math.toDegrees(Math.atan2(-look.x, look.z));
        float pitch = (float)Math.toDegrees(Math.atan2(-look.y, look.horizontalDistance()));
        enqueue(new View(dimension, pos, yaw, pitch, Minecraft.getInstance().options.fov().get()), peek, pair, jpeg);
    }

    private static void enqueue(View view, UUID peek, UUID pair, Consumer<byte[]> jpeg) {
        // A single traversal may populate both a waypoint and a history endpoint.
        for (Job job : jobs) {
            if (!job.exposed && Objects.equals(job.peek, peek) && Objects.equals(job.pair,pair)
                    && job.view.equals(view) && job.callbacks.size() < 4) {
                job.callbacks.add(jpeg);
                return;
            }
        }
        if (jobs.size() >= 8) {
            jpeg.accept(null);
            return;
        }
        var job = new Job(view, peek, pair);
        job.callbacks.add(jpeg);
        jobs.add(job);
    }

    static void cancel(Consumer<byte[]> callback) {
        // Several requests may share one view. Drop only the cancelled exposure, even
        // when its cold entrance and a second shot have exactly the same camera.
        for (Job job : List.copyOf(jobs))
            if (job.callbacks.remove(callback) && job.callbacks.isEmpty()) job.finish(null);
    }

    public static void tick() {
        SceneReadback.releaseIdle();
        if (jobs.isEmpty()) return;
        long now = System.nanoTime();
        for (Job job : List.copyOf(jobs)) {
            if (now - job.started < TIMEOUT) {
                job.poll(Minecraft.getInstance());
                continue;
            }
            Diagnostics.debug("SNAPSHOT_CAMERA_TIMEOUT dimension={} exposed={} terrain={}",
                    job.view.dimension(), job.exposed, job.terrain);
            job.finish(null);
        }
    }

    public static void clear() {
        encoder.getQueue().clear();
        for (Job job : List.copyOf(jobs)) job.finish(null);
        SceneReadback.clear();
    }

    public static boolean drawing() { return drawing == Thread.currentThread(); }

    // Called inside the existing level draw, never recursively from another camera pass.
    public static void frame(LevelRenderer renderer, float partial) {
        if (jobs.isEmpty() || drawing != null) return;
        UUID session = PortalPeekClient.snapshotSession();
        if (PortalPeekClient.inView() && session == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (renderer != mc.levelRenderer || mc.level == null || mc.player == null || mc.getOverlay() != null) return;
        for (int i = 0; i < jobs.size(); i++) {
            Job job = jobs.get(i);
            if (job.exposed || !Objects.equals(job.peek, session)
                    || !mc.level.dimension().location().equals(job.view.dimension())) continue;
            if (job.pair!=null && !job.urgent && System.nanoTime()-job.started<ARRIVAL_DELAY) continue;
            try {
                if (!job.terrain.available(mc, job.view)) continue;
                // Do not move a blocked camera through a wall or keep retrying until someone mines it.
                BlockPos eye = BlockPos.containing(job.view.eye());
                if (mc.level.getBlockState(eye).isSolidRender(mc.level, eye)) {
                    Diagnostics.debug("SNAPSHOT_CAMERA_OBSTRUCTED dimension={}", job.view.dimension());
                    job.finish(null);
                    return;
                }
                drawing = Thread.currentThread();
                try {
                    job.transfer = SceneRenderer.draw(mc, job.view, partial, job.terrain);
                } finally {
                    drawing = null;
                }
                if (job.transfer == null) {
                    // At most one visibility pass (and three missing mesh submissions) per frame.
                    // Give other cameras a turn while these sections finish asynchronously.
                    jobs.remove(i);
                    jobs.add(job);
                    return;
                }
                if (Diagnostics.isDetailed()) Diagnostics.debug("SNAPSHOT_CAMERA_READY dimension={} terrain={} pair={} urgent={} ageMs={}",
                        job.view.dimension(), job.terrain,job.pair,job.urgent,
                        TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-job.started));
                // A withdrawal can end the view now. The queued readback already owns this
                // frame and is polled from the client tick without re-entering the exit world.
                job.exposed = true;
            } catch (RuntimeException | LinkageError failure) {
                Diagnostics.warn("SNAPSHOT_CAMERA_FAILED dimension={}", job.view.dimension(), failure);
                job.finish(null);
            }
            return;
        }
    }

    private static byte[] encode(int[] pixels) {
        try {
            // OpenGL rows start at the bottom. TYPE_INT_RGB also drops the framebuffer's alpha.
            BufferedImage image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
            image.setRGB(0, 0, WIDTH, HEIGHT, pixels, WIDTH * (HEIGHT - 1), -WIDTH);
            boolean dark = true;
            for (int pixel : pixels) {
                if ((pixel & 0x00ffffff) != 0) { dark = false; break; }
            }
            if (dark) {
                Diagnostics.debug("SNAPSHOT_CAMERA_EMPTY");
                return null;
            }
            var writer = ImageIO.getImageWritersByFormatName("jpeg").next();
            try {
                ImageWriteParam param = writer.getDefaultWriteParam();
                param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                for (float quality : new float[]{.91F, .76F}) {
                    param.setCompressionQuality(quality);
                    var bytes = new ByteArrayOutputStream(64 * 1024);
                    try (var stream = new MemoryCacheImageOutputStream(bytes)) {
                        writer.setOutput(stream);
                        writer.write(null, new IIOImage(image, null, null), param);
                    }
                    if (bytes.size() <= MAX_BYTES) {
                        Diagnostics.debug("SNAPSHOT_CAMERA_JPEG bytes={}", bytes.size());
                        return bytes.toByteArray();
                    }
                }
            } finally {
                writer.dispose();
            }
        } catch (RuntimeException | IOException | LinkageError failure) {
            Diagnostics.warn("SNAPSHOT_CAMERA_ENCODE_FAILED", failure);
        }
        return null;
    }
}
