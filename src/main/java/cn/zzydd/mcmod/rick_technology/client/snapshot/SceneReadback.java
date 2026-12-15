package cn.zzydd.mcmod.rick_technology.client.snapshot;

import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL21;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL32;

import java.util.concurrent.TimeUnit;

import static cn.zzydd.mcmod.rick_technology.client.snapshot.SceneCapture.HEIGHT;
import static cn.zzydd.mcmod.rick_technology.client.snapshot.SceneCapture.WIDTH;

/** Render-thread storage for the current connection. Only the detached int[] goes to ImageIO. */
final class SceneReadback {
    private static final int BYTES = WIDTH * HEIGHT * Integer.BYTES;
    private static final int PACK = GL21.GL_PIXEL_PACK_BUFFER;
    private static final long IDLE = TimeUnit.SECONDS.toNanos(8);
    private static TextureTarget target;
    private static int spare;
    private static int pending;
    private static long lastUse;

    private int buffer;
    private long fence;
    private int[] immediate;

    static TextureTarget target() {
        lastUse = System.nanoTime();
        if (target == null) target = new TextureTarget(WIDTH, HEIGHT, true, Minecraft.ON_OSX);
        return target;
    }

    static void releaseIdle() {
        if (target != null && pending == 0 && System.nanoTime() - lastUse >= IDLE) clear();
    }

    static void clear() {
        if (target != null) {
            target.destroyBuffers();
            target = null;
            Minecraft.getInstance().getMainRenderTarget().bindWrite(true);
        }
        if (spare != 0) GL15.glDeleteBuffers(spare);
        spare = 0;
    }

    static SceneReadback read(TextureTarget frame) {
        int stride = GL11.glGetInteger(GL11.GL_PACK_ROW_LENGTH);
        int skipX = GL11.glGetInteger(GL11.GL_PACK_SKIP_PIXELS);
        int skipY = GL11.glGetInteger(GL11.GL_PACK_SKIP_ROWS);
        int previous = GL11.glGetInteger(GL21.GL_PIXEL_PACK_BUFFER_BINDING);
        var transfer = new SceneReadback();
        try {
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, frame.frameBufferId);
            RenderSystem.pixelStore(GL11.GL_PACK_ROW_LENGTH, 0);
            RenderSystem.pixelStore(GL11.GL_PACK_SKIP_PIXELS, 0);
            RenderSystem.pixelStore(GL11.GL_PACK_SKIP_ROWS, 0);
            // Preserve this very camera frame even during a burst. Do not queue a later
            // exposure when both transfers are busy or the driver lacks sync objects.
            if (pending < 2 && GL.getCapabilities().OpenGL32) {
                transfer.begin();
            } else {
                GL15.glBindBuffer(PACK, 0);
                transfer.immediate = new int[WIDTH * HEIGHT];
                GL11.glReadPixels(0, 0, WIDTH, HEIGHT, GL12.GL_BGRA, GL12.GL_UNSIGNED_INT_8_8_8_8_REV, transfer.immediate);
            }
            return transfer;
        } finally {
            GL15.glBindBuffer(PACK, previous);
            RenderSystem.pixelStore(GL11.GL_PACK_ROW_LENGTH, stride);
            RenderSystem.pixelStore(GL11.GL_PACK_SKIP_PIXELS, skipX);
            RenderSystem.pixelStore(GL11.GL_PACK_SKIP_ROWS, skipY);
        }
    }

    private void begin() {
        buffer = spare == 0 ? GL15.glGenBuffers() : spare;
        boolean allocate = spare == 0;
        spare = 0;
        pending++;
        try {
            GL15.glBindBuffer(PACK, buffer);
            if (allocate) GL15.glBufferData(PACK, BYTES, GL15.GL_STREAM_READ);
            GL11.glReadPixels(0, 0, WIDTH, HEIGHT, GL12.GL_BGRA, GL12.GL_UNSIGNED_INT_8_8_8_8_REV, 0L);
            fence = GL32.glFenceSync(GL32.GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
        } catch (RuntimeException | LinkageError failure) {
            discard();
            throw failure;
        }
    }

    /** A null result leaves ownership with this job, including across a peek withdrawal. */
    int[] poll() {
        if (immediate != null) return immediate;
        if (fence != 0 && GL32.glClientWaitSync(fence, 0, 0L) == GL32.GL_TIMEOUT_EXPIRED) return null;
        int previous = GL11.glGetInteger(GL21.GL_PIXEL_PACK_BUFFER_BINDING);
        try {
            GL15.glBindBuffer(PACK, buffer);
            int[] pixels = new int[WIDTH * HEIGHT];
            GL15.glGetBufferSubData(PACK, 0, pixels);
            if (spare == 0) {
                spare = buffer;
                buffer = 0;
                pending--;
            }
            return pixels;
        } finally {
            GL15.glBindBuffer(PACK, previous);
            discard();
        }
    }

    void discard() {
        if (fence != 0) GL32.glDeleteSync(fence);
        fence = 0;
        if (buffer != 0) {
            GL15.glDeleteBuffers(buffer);
            buffer = 0;
            pending--;
        }
    }
}
