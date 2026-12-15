package cn.zzydd.mcmod.rick_technology.portal;

import cn.zzydd.mcmod.rick_technology.config.ServerConfig.PortalPairLimits;
import cn.zzydd.mcmod.rick_technology.network.OwnedPortalsPacket;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Per-opener view of pairs. An entrance waiting for a destination is selectable but reserves no quota. */
final class OwnedPortalPairs {
    private static final Comparator<Pair> BY_OPEN_ORDER = Comparator.comparingLong(Pair::order)
            .thenComparing(Pair::id);
    private static final PortalPairLimits FOLLOW_SERVER = new PortalPairLimits(0, 0, 0);
    private final Map<UUID, Owner> owners = new HashMap<>();

    void waiting(PortalEntity entrance, boolean emergency) {
        put(new Pair(entrance.pairId(), Long.MAX_VALUE, entrance.style(), emergency, List.of(entrance)));
    }

    void committed(PortalEntity entrance, PortalEntity destination) {
        put(new Pair(entrance.pairId(), entrance.pairOpeningOrder(), entrance.style(),
                entrance.isEmergencyPair(), List.of(entrance, destination)));
    }

    private void put(Pair pair) {
        Owner owner = owners.computeIfAbsent(pair.endpoints().get(0).ownerId(), ignored -> new Owner());
        owner.pairs.put(pair.id(), pair);
        owner.revision++;
    }

    void remove(UUID ownerId, UUID pairId) {
        Owner owner = owners.get(ownerId);
        if (owner != null && owner.pairs.remove(pairId) != null) owner.revision++;
    }

    void personalLimits(UUID ownerId, int blue, int green, int yellow) {
        owners.computeIfAbsent(ownerId, ignored -> new Owner()).limits = new PortalPairLimits(
                personalLimit(blue), personalLimit(green), personalLimit(yellow));
    }

    private static int personalLimit(int requested) {
        return requested == 0 ? 0 : Math.max(1, Math.min(100, requested));
    }

    int effectiveLimit(UUID ownerId, PortalStyle style, PortalPairLimits configured) {
        Owner owner = owners.get(ownerId);
        int ceiling = configured.forStyle(style);
        int requested = owner == null ? 0 : owner.limits.forStyle(style);
        return requested == 0 ? ceiling : Math.min(requested, ceiling);
    }

    Set<UUID> owners() {
        return Set.copyOf(owners.keySet());
    }

    void clear() {
        owners.clear();
    }

    long revision(UUID ownerId) {
        Owner owner = owners.get(ownerId);
        return owner == null ? 0L : owner.revision;
    }

    boolean isCandidate(UUID ownerId, UUID pairId) {
        Owner owner = owners.get(ownerId);
        Pair pair = owner == null ? null : owner.pairs.get(pairId);
        return pair != null && pair.selectable();
    }

    List<Pair> candidates(UUID ownerId) {
        Owner owner = owners.get(ownerId);
        if (owner == null) return List.of();
        return owner.pairs.values().stream().filter(Pair::selectable).sorted(BY_OPEN_ORDER).toList();
    }

    List<UUID> excess(UUID ownerId, PortalStyle style, PortalPairLimits configured) {
        Owner owner = owners.get(ownerId);
        if (owner == null) return List.of();
        List<Pair> sameColor = owner.pairs.values().stream()
                .filter(pair -> !pair.pending() && !pair.emergency() && pair.style() == style && pair.selectable())
                .sorted(BY_OPEN_ORDER).toList();
        int excess = sameColor.size() - effectiveLimit(ownerId, style, configured);
        return excess <= 0 ? List.of() : sameColor.subList(0, excess).stream().map(Pair::id).toList();
    }

    int greenRemaining(UUID ownerId) {
        Owner owner = owners.get(ownerId);
        if (owner == null) return 0;
        return owner.pairs.values().stream()
                .filter(pair -> !pair.pending() && !pair.emergency() && pair.style() == PortalStyle.GREEN
                        && pair.endpoints().get(0).usesOrdinaryCountdown() && pair.selectable())
                .mapToInt(Pair::remainingLifetime).min().orElse(0);
    }

    int aimedLifetime(ServerPlayer player, UUID pairId) {
        Owner owner = owners.get(player.getUUID());
        Pair pair = owner == null ? null : owner.pairs.get(pairId);
        return pair != null && !pair.pending() && pair.selectable()
                && pair.endpoints().stream().anyMatch(door -> door.level() == player.level())
                ? pair.remainingLifetime() : 0;
    }

    List<OwnedPortalsPacket.Pair> snapshot(ServerPlayer player) {
        long now = player.level().getGameTime();
        return candidates(player.getUUID()).stream().map(pair -> new OwnedPortalsPacket.Pair(
                pair.id(), pair.order(), pair.style(), pair.emergency(),
                pair.pending() ? -1L : now + pair.remainingLifetime(),
                pair.endpoints().stream().map(door -> new OwnedPortalsPacket.Endpoint(
                        door.getUUID(), door.getId(), door.level().dimension().location(),
                        door.position(), door.normal())).toList())).toList();
    }

    private static final class Owner {
        private final Map<UUID, Pair> pairs = new LinkedHashMap<>();
        private PortalPairLimits limits = FOLLOW_SERVER;
        private long revision;
    }

    record Pair(UUID id, long order, PortalStyle style, boolean emergency, List<PortalEntity> endpoints) {
        boolean pending() {
            return endpoints.size() == 1;
        }

        boolean selectable() {
            return endpoints.stream().allMatch(portal -> !portal.isRemoved() && !portal.pairSealed()
                    && portal.acceptsPassagePhase())
                    && (pending() || remainingLifetime() > 0);
        }

        int remainingLifetime() {
            // Either end can initiate natural closure, even if the two loaded on different ticks.
            return endpoints.stream().mapToInt(PortalEntity::remainingLifetime).min().orElse(0);
        }
    }

    /** The high-water mark lives in the main save, including when both endpoints are external. */
    static final class OpeningOrder extends SavedData {
        private static final String DATA_NAME = "rick_technology_portal_opening_order";
        private long last;

        private static OpeningOrder load(CompoundTag tag) {
            OpeningOrder order = new OpeningOrder();
            order.last = Math.max(0, tag.getLong("Last"));
            return order;
        }

        static OpeningOrder get(MinecraftServer server) {
            return server.overworld().getDataStorage().computeIfAbsent(OpeningOrder::load, OpeningOrder::new, DATA_NAME);
        }

        long next() {
            observe(last + 1);
            return last;
        }

        void observe(long order) {
            if (order <= last) return;
            last = order;
            setDirty();
        }

        @Override public CompoundTag save(CompoundTag tag) {
            tag.putLong("Last", last);
            return tag;
        }
    }
}
