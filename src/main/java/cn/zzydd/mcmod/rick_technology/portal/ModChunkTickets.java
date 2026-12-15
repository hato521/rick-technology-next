package cn.zzydd.mcmod.rick_technology.portal;

import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import com.mojang.datafixers.util.Pair;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraftforge.common.world.ForgeChunkManager;
import net.minecraftforge.common.world.ForgeChunkManager.TicketHelper;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.util.Collection;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Portal endpoint chunk tickets for Forge 1.20.1. The NeoForge TicketController
 * does not exist here; ForgeChunkManager.forceChunk keeps the minimal footprint
 * loaded while the portal lives. A SavedData ledger remains authoritative and
 * orphan tickets are released after a grace period on level load.
 */
public final class ModChunkTickets {
    private static final net.minecraft.server.level.TicketType<UUID> PREPARATION =
            net.minecraft.server.level.TicketType.create("rick_technology_portal_preparation", UUID::compareTo);
    private static final long VALIDATION_GRACE_TICKS = 200L;
    private static final Map<ServerLevel, Map<UUID, PendingTicketValidation>> PENDING_VALIDATION =
            new IdentityHashMap<>();

    public static void register() {
        ForgeChunkManager.setForcedChunkLoadingCallback(
                RickPortalTechnology.MOD_ID, ModChunkTickets::validateLoadedTickets);
    }

    public static boolean forceChunk(ServerLevel level, Entity owner, int x, int z, boolean add) {
        return ForgeChunkManager.forceChunk(level, RickPortalTechnology.MOD_ID, owner, x, z, add, true);
    }

    private static boolean forceChunk(ServerLevel level, UUID owner, int x, int z, boolean add, boolean ticking) {
        return ForgeChunkManager.forceChunk(level, RickPortalTechnology.MOD_ID, owner, x, z, add, ticking);
    }

    /** Forge forceChunk synchronously fetches a FULL chunk on first add. Plain region tickets
     * enqueue the same bounded footprint and expire with this request or this server session. */
    static void acquirePreparationTickets(ServerLevel level, UUID owner, Collection<ChunkPos> chunks) {
        for (ChunkPos chunk : chunks) level.getChunkSource().addRegionTicket(PREPARATION, chunk, 2, owner);
    }

    static void releasePreparationTickets(ServerLevel level, UUID owner, Collection<ChunkPos> chunks) {
        for (ChunkPos chunk : chunks) level.getChunkSource().removeRegionTicket(PREPARATION, chunk, 2, owner);
    }

    public static void validateLoadedTickets(ServerLevel level, TicketHelper helper) {
        PortalTicketLedger ledger = PortalTicketLedger.get(level);
        if (!ledger.initialized()) {
            ledger.importExisting(helper.getEntityTickets().keySet());
        }
        for (var entry : helper.getEntityTickets().entrySet()) {
            UUID owner = entry.getKey();
            if (!ledger.contains(owner)) helper.removeAllTickets(owner);
            else queueValidation(level, owner, entry.getValue());
        }
    }

    private static void queueValidation(ServerLevel level, UUID owner, Pair<LongSet, LongSet> tickets) {
        Set<Long> ticking = new LinkedHashSet<>();
        tickets.getFirst().forEach(ticking::add);
        Set<Long> nonTicking = new LinkedHashSet<>();
        tickets.getSecond().forEach(nonTicking::add);
        PENDING_VALIDATION.computeIfAbsent(level, ignored -> new HashMap<>())
                .put(owner, new PendingTicketValidation(
                        ticking, nonTicking, level.getGameTime() + VALIDATION_GRACE_TICKS));
    }

    public static void confirmPortalLoaded(ServerLevel level, UUID owner) {
        Map<UUID, PendingTicketValidation> pending = PENDING_VALIDATION.get(level);
        if (pending == null) return;
        pending.remove(owner);
        if (pending.isEmpty()) PENDING_VALIDATION.remove(level);
    }

    @SubscribeEvent
    public static void afterLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (!(event.level instanceof ServerLevel level)) return;
        Map<UUID, PendingTicketValidation> pending = PENDING_VALIDATION.get(level);
        if (pending == null || pending.isEmpty()) return;
        long now = level.getGameTime();
        var iterator = pending.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            PendingTicketValidation validation = entry.getValue();
            if (now < validation.deadline()) continue;
            UUID owner = entry.getKey();
            for (long chunk : validation.tickingChunks()) {
                forceChunk(level, owner, ChunkPos.getX(chunk), ChunkPos.getZ(chunk), false, true);
            }
            for (long chunk : validation.nonTickingChunks()) {
                forceChunk(level, owner, ChunkPos.getX(chunk), ChunkPos.getZ(chunk), false, false);
            }
            PortalTicketLedger.get(level).remove(owner);
            iterator.remove();
        }
        if (pending.isEmpty()) PENDING_VALIDATION.remove(level);
    }

    public static void clearServer(MinecraftServer server) {
        PENDING_VALIDATION.keySet().removeIf(level -> level.getServer() == server);
    }

    private record PendingTicketValidation(Set<Long> tickingChunks, Set<Long> nonTickingChunks,
                                           long deadline) {
    }

    private ModChunkTickets() {
    }
}
