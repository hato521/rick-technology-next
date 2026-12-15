package cn.zzydd.mcmod.rick_technology.portal;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import java.util.*;
import java.util.concurrent.*;

/**
 * A bounded, server-thread-owned request for the target portal's one-to-four
 * chunks. Tickets start generation; tick() only observes already completed FULL
 * chunks through getChunkNow and therefore never waits on the server thread.
 */
final class PortalChunkPreparation {
    private final MinecraftServer server;
    private final ServerLevel level;
    private final UUID ticketOwner = UUID.randomUUID();
    private final List<ChunkPos> chunks;
    private final long deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(60L);
    private final CompletableFuture<Void> future = new CompletableFuture<>();
    private boolean ticketsReleased;

    PortalChunkPreparation(MinecraftServer server, ServerLevel level, List<ChunkPos> chunks) {
        this.server = server;
        this.level = level;
        this.chunks = List.copyOf(chunks);
        try {
            ModChunkTickets.acquirePreparationTickets(level, ticketOwner, this.chunks);
        } catch (RuntimeException error) {
            fail(error);
        }
    }

    CompletableFuture<Void> future() {
        return future;
    }

    void tick() {
        if (future.isDone()) return;
        if (server.getLevel(level.dimension()) != level) {
            fail(new IllegalStateException("Target level was unloaded during portal preparation"));
            return;
        }
        if (System.nanoTime() >= deadlineNanos) {
            fail(new TimeoutException("Portal target chunk preparation exceeded 60 seconds"));
            return;
        }
        try {
            for (ChunkPos chunk : chunks) {
                if (level.getChunkSource().getChunkNow(chunk.x, chunk.z) == null) return;
            }
            future.complete(null);
        } catch (RuntimeException error) {
            fail(error);
        }
    }

    void cancel() {
        releaseTickets();
        future.completeExceptionally(new CancellationException("Portal chunk preparation cancelled"));
    }

    private void fail(Throwable error) {
        releaseTickets();
        future.completeExceptionally(error);
    }

    void releaseTickets() {
        if (ticketsReleased) return;
        ticketsReleased = true;
        ModChunkTickets.releasePreparationTickets(level, ticketOwner, chunks);
    }
}

