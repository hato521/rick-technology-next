package cn.zzydd.mcmod.rick_technology.client.peek;

import cn.zzydd.mcmod.rick_technology.Diagnostics;
import com.sonicether.soundphysics.SoundPhysicsMod;
import com.sonicether.soundphysics.world.CachingClientLevel;
import com.sonicether.soundphysics.world.ClonedClientLevel;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;

import java.lang.ref.WeakReference;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/** Loaded only by the Sound Physics 1.5.1 client hooks. One evaluation sees one listener and one clone. */
public final class PortalAcoustics {
    public record Listener(ClientLevel level, LocalPlayer player, Vec3 eye, boolean underwater, long tick) {}
    public record Evaluation(Listener listener, ClonedClientLevel cloneLevel) {}
    private static volatile Listener current;
    // Render-thread scope for a forwarded exit sound dispatched while Minecraft.level is the body world.
    public static ClientLevel forwardedLevel;
    public static final ThreadLocal<WeakReference<ClientLevel>> CHANNEL_WORLD = new ThreadLocal<>();
    public static final ThreadLocal<Evaluation> EVALUATION = new ThreadLocal<>();

    private PortalAcoustics() {}

    public static void listen(Camera camera) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = PortalPeekClient.soundLevel(camera, mc.level);
        boolean ordinary = camera == mc.gameRenderer.getMainCamera();
        if (level == null || mc.player == null || !camera.isInitialized()
                || ordinary && (camera.getEntity() == null || camera.getEntity().level() != level)) {
            current = null;
            return;
        }
        boolean underwater = ordinary ? mc.player.isUnderWater() : camera.getFluidInCamera() == FogType.WATER;
        current = new Listener(level, mc.player, camera.getPosition(), underwater, level.getGameTime());
    }

    public static void unload(ClientLevel level) {
        Listener listener = current;
        if (listener != null && (listener.level == level || listener.player.level() == level)) current = null;
    }

    public static Evaluation begin(Vec3 source, ResourceLocation sound) {
        Listener listener = current;
        if (listener == null || source.equals(Vec3.ZERO)) return null;
        WeakReference<ClientLevel> origin = CHANNEL_WORLD.get();
        if (origin != null && origin.get() != listener.level) {
            return Reason.WORLD.skip(sound, source, listener);
        }
        double distance = source.distanceTo(listener.eye);
        if (!(distance <= SoundPhysicsMod.CONFIG.maxSoundProcessingDistance.get())) {
            return Reason.DISTANCE.skip(sound, source, listener);
        }
        // Read the mod's atomic cache slot once. Never use its unsafe live-world proxy on the sound thread.
        ClonedClientLevel clone = ((CachingClientLevel) listener.level).sound_physics_remastered$getCachedClone();
        if (clone == null) return Reason.NO_CLONE.skip(sound, source, listener);
        long age = listener.tick - clone.getTick();
        if (SoundPhysicsMod.CONFIG.unsafeLevelAccess.get() || age < 0 || age > SoundPhysicsMod.CONFIG.levelCloneMaxRetainTicks.get()
                || !hasChunk(clone, listener.eye) || !hasChunk(clone, source)) {
            return Reason.STALE_CLONE.skip(sound, source, listener);
        }
        return new Evaluation(listener, clone);
    }

    private static boolean hasChunk(ClonedClientLevel clone, Vec3 point) {
        BlockPos pos = BlockPos.containing(point);
        return clone.getChunk(pos.getX() >> 4, pos.getZ() >> 4) != null;
    }

    private enum Reason {
        WORLD, DISTANCE, NO_CLONE, STALE_CLONE;
        private final AtomicLong last = new AtomicLong(Long.MIN_VALUE);

        Evaluation skip(ResourceLocation sound, Vec3 source, Listener listener) {
            if (Diagnostics.isDetailed()) {
                long now = System.nanoTime(), before = last.get();
                if ((before == Long.MIN_VALUE || now - before >= TimeUnit.SECONDS.toNanos(5)) && last.compareAndSet(before, now)) {
                    Diagnostics.debug("PORTAL_SOUND_FALLBACK reason={} sound={} distance={} listenerTick={}",
                            this, sound, source.distanceTo(listener.eye), listener.tick);
                }
            }
            return null;
        }
    }
}
