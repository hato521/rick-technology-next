package cn.zzydd.mcmod.rick_technology.portal;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** The actual loaded endpoints, including opening and closing entities, outside vanilla's packed section range. */
final class PortalEndpointIndex {
    private final Map<UUID, Set<PortalEntity>> byPair = new HashMap<>();
    private final Map<UUID, Endpoint> byEntity = new HashMap<>();
    private final Map<ResourceLocation, Map<Long, Set<UUID>>> byChunk = new HashMap<>();
    private final Map<ServerLevel, Integer> yellowByLevel = new IdentityHashMap<>();

    boolean add(ServerLevel level, PortalEntity portal) {
        UUID id = portal.getUUID();
        if (byEntity.containsKey(id)) return false;
        ResourceLocation dimension = level.dimension().location();
        Set<Long> chunks = chunks(portal.getBoundingBox());
        byEntity.put(id, new Endpoint(dimension, portal, chunks));
        byPair.computeIfAbsent(portal.pairId(), ignored -> new LinkedHashSet<>()).add(portal);
        Map<Long, Set<UUID>> dimensionIndex = byChunk.computeIfAbsent(dimension, ignored -> new HashMap<>());
        for (long chunk : chunks) dimensionIndex.computeIfAbsent(chunk, ignored -> new LinkedHashSet<>()).add(id);
        if (portal.style() == PortalStyle.YELLOW) yellowByLevel.merge(level, 1, Integer::sum);
        return true;
    }

    boolean remove(ServerLevel level, PortalEntity portal) {
        UUID id = portal.getUUID();
        Endpoint removed = byEntity.get(id);
        if (removed == null || removed.portal() != portal) return false;
        byEntity.remove(id);
        Set<PortalEntity> pair = byPair.get(portal.pairId());
        pair.remove(portal);
        if (pair.isEmpty()) byPair.remove(portal.pairId());
        Map<Long, Set<UUID>> dimensionIndex = byChunk.get(removed.dimension());
        for (long chunk : removed.chunks()) {
            Set<UUID> bucket = dimensionIndex.get(chunk);
            bucket.remove(id);
            if (bucket.isEmpty()) dimensionIndex.remove(chunk);
        }
        if (dimensionIndex.isEmpty()) byChunk.remove(removed.dimension());
        if (portal.style() == PortalStyle.YELLOW)
            yellowByLevel.computeIfPresent(level, (key, count) -> count == 1 ? null : count - 1);
        return true;
    }

    Set<PortalEntity> pair(UUID pairId) {
        return byPair.getOrDefault(pairId, Set.of());
    }

    @Nullable PortalEntity endpoint(ResourceLocation dimension, UUID id) {
        Endpoint entry = byEntity.get(id);
        return entry != null && entry.dimension().equals(dimension) && !entry.portal().isRemoved()
                ? entry.portal() : null;
    }

    List<PortalEntity> loaded() {
        if (byEntity.isEmpty()) return List.of();
        return byEntity.values().stream().map(Endpoint::portal).filter(portal -> !portal.isRemoved()).toList();
    }

    List<PortalEntity> nearby(ServerLevel level, AABB bounds, @Nullable Entity mover) {
        Map<Long, Set<UUID>> dimensionIndex = byChunk.get(level.dimension().location());
        if (dimensionIndex == null) return List.of();
        int minX = Mth.floor(bounds.minX) >> 4;
        int maxX = Mth.floor(bounds.maxX) >> 4;
        int minZ = Mth.floor(bounds.minZ) >> 4;
        int maxZ = Mth.floor(bounds.maxZ) >> 4;
        // Read one bucket directly. Only a second populated bucket can repeat an endpoint.
        // Keep the original X/Z visitation and insertion order for overlapping doors.
        Set<UUID> first = null, merged = null;
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                Set<UUID> bucket = dimensionIndex.get(ChunkPos.asLong(x, z));
                if (bucket == null) continue;
                if (first == null) first = bucket;
                else {
                    if (merged == null) merged = new LinkedHashSet<>(first);
                    merged.addAll(bucket);
                }
            }
        }
        if (first == null) return new ArrayList<>(0);
        return inLevel(level, merged == null ? first : merged, mover);
    }

    List<PortalEntity> inLevel(ServerLevel level) {
        Map<Long, Set<UUID>> dimensionIndex = byChunk.get(level.dimension().location());
        if (dimensionIndex == null) return List.of();
        Set<UUID> candidates = new LinkedHashSet<>();
        for (Set<UUID> bucket : dimensionIndex.values()) candidates.addAll(bucket);
        return inLevel(level, candidates, null);
    }

    private List<PortalEntity> inLevel(ServerLevel level, Set<UUID> candidates, @Nullable Entity mover) {
        List<PortalEntity> portals = new ArrayList<>(candidates.size());
        for (UUID id : candidates) {
            PortalEntity portal = endpoint(level.dimension().location(), id);
            if (portal == null || portal.level() != level) continue;
            if (mover != null && InitialOverlap.skipContact(portal, mover)) continue;
            portals.add(portal);
        }
        return portals;
    }

    boolean hasLoadedPortals(ServerLevel level) {
        return byChunk.containsKey(level.dimension().location());
    }

    boolean hasLoadedYellowPortalEndpoints(ServerLevel level) {
        return yellowByLevel.containsKey(level);
    }

    void clear() {
        byPair.clear();
        byEntity.clear();
        byChunk.clear();
        yellowByLevel.clear();
    }

    Set<Long> loadedChunkKeys(ServerLevel level) {
        Map<Long, Set<UUID>> dimensionIndex = byChunk.get(level.dimension().location());
        return dimensionIndex == null ? Set.of() : Set.copyOf(dimensionIndex.keySet());
    }

    @Nullable int[] yBounds(ServerLevel level, long chunk) {
        var dimensionIndex = byChunk.get(level.dimension().location());
        if (dimensionIndex == null) return null;
        Set<UUID> ids = dimensionIndex.get(chunk);
        if (ids == null) return null;
        int min = Integer.MAX_VALUE;
        int max = Integer.MIN_VALUE;
        for (UUID id : ids) {
            PortalEntity portal = endpoint(level.dimension().location(), id);
            if (portal == null || portal.level() != level) continue;
            int y = Mth.floor(portal.getY());
            min = Math.min(min, y);
            max = Math.max(max, y);
        }
        return min == Integer.MAX_VALUE ? null : new int[]{min, max};
    }

    private static Set<Long> chunks(AABB bounds) {
        int minX = Mth.floor(bounds.minX) >> 4;
        int maxX = Mth.floor(bounds.maxX) >> 4;
        int minZ = Mth.floor(bounds.minZ) >> 4;
        int maxZ = Mth.floor(bounds.maxZ) >> 4;
        Set<Long> chunks = new LinkedHashSet<>();
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) chunks.add(ChunkPos.asLong(x, z));
        }
        return chunks;
    }

    private record Endpoint(ResourceLocation dimension, PortalEntity portal, Set<Long> chunks) {}
}
