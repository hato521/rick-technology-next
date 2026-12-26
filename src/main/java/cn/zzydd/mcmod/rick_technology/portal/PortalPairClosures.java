package cn.zzydd.mcmod.rick_technology.portal;

import cn.zzydd.mcmod.rick_technology.Diagnostics;
import cn.zzydd.mcmod.rick_technology.api.PortalLifecycle;
import cn.zzydd.mcmod.rick_technology.api.PortalLifecycle.CloseReason;
import cn.zzydd.mcmod.rick_technology.api.PortalLifecycle.Closed;
import cn.zzydd.mcmod.rick_technology.api.PortalLifecycle.Closing;
import cn.zzydd.mcmod.rick_technology.network.HeldGunDisplays;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;

/** Owns paired closing until both animations reach the terminal tick. */
final class PortalPairClosures {
    private final PortalEndpointIndex endpoints;
    private final OwnedPortalPairs owned;
    private final BiConsumer<UUID, UUID> cancelPreparation;
    private final Map<UUID, DeferredClose> deferred = new LinkedHashMap<>();
    private final Map<UUID, Animation> animating = new LinkedHashMap<>();
    private final Map<UUID, List<UUID>> holds = new LinkedHashMap<>();
    private final Set<UUID> recovered = new java.util.LinkedHashSet<>();

    PortalPairClosures(PortalEndpointIndex endpoints, OwnedPortalPairs owned, BiConsumer<UUID, UUID> cancelPreparation) {
        this.endpoints = endpoints;
        this.owned = owned;
        this.cancelPreparation = cancelPreparation;
    }

    void defer(UUID pairId, @Nullable UUID closer, CloseReason reason) {
        seal(pairId);
        deferred.putIfAbsent(pairId, new DeferredClose(closer, reason));
    }

    void finishDeferred(MinecraftServer server) {
        if (deferred.isEmpty()) return;
        for (UUID pairId : List.copyOf(deferred.keySet())) {
            DeferredClose close = deferred.remove(pairId);
            if (close == null) continue;
            var closer = close.closer() == null ? null : server.getPlayerList().getPlayer(close.closer());
            close(server, pairId, closer, close.reason());
        }
    }

    void close(MinecraftServer server, UUID pairId, @Nullable LivingEntity closer, CloseReason reason) {
        close(server, List.of(pairId), closer, reason);
    }

    void close(MinecraftServer server, List<UUID> pairIds, @Nullable LivingEntity closer, CloseReason reason) {
        for (UUID pairId : pairIds) {
            if (deferred.containsKey(pairId)) continue;
            Animation current = animating.get(pairId);
            if (current == null) {
                start(server, pairId, closer, reason, false);
            } else if (current.held) {
                // Expiry, replacement, or an invalidated trap takes ownership of this animation.
                current.event = new Closing(current.event.endpoints, reason, current.event.fullyFormed, closer);
                current.held = false;
                commit(server, pairId, current);
                PortalLifecycle.post(current.event);
            }
        }
    }

    void hold(ServerPlayer player, List<UUID> pairIds) {
        if (pairIds.isEmpty() || holds.putIfAbsent(player.getUUID(), pairIds) != null) return;
        for (UUID pairId : pairIds) start(player.server, pairId, player, CloseReason.OWNER, true);
    }

    void release(UUID owner) {
        release(owner, true);
    }

    void releaseForShutdown() {
        for (UUID owner : List.copyOf(holds.keySet())) release(owner, false);
    }

    private void release(UUID owner, boolean resumePreparation) {
        List<UUID> pairs = holds.remove(owner);
        if (pairs == null) return;
        for (UUID pairId : pairs) {
            Animation animation = animating.get(pairId);
            if (animation == null || !animation.held || deferred.containsKey(pairId)
                    || animation.event.endpoints.stream().anyMatch(PortalEntity::isRemoved)) continue;
            animating.remove(pairId);
            for (PortalEntity endpoint : animation.event.endpoints) endpoint.reopenFromHold();
            if (resumePreparation) {
                for (PortalEntity endpoint : animation.event.endpoints) PortalPairService.refreshTransmissionState(endpoint);
                animation.resumePreparation();
            }
            Diagnostics.debug("PORTAL_CLOSE_RELEASED pair={}", pairId);
        }
    }

    void releaseUnavailable(MinecraftServer server) {
        if (holds.isEmpty()) return;
        for (UUID owner : List.copyOf(holds.keySet())) {
            ServerPlayer player = server.getPlayerList().getPlayer(owner);
            if (player == null || !player.isAlive()) release(owner);
        }
    }

    boolean tracks(UUID pairId) { return animating.containsKey(pairId) || recovered.contains(pairId); }

    void restore(PortalEntity endpoint) {
        if (endpoint.committedClose() != null && !animating.containsKey(endpoint.pairId())) recovered.add(endpoint.pairId());
    }

    void afterHold(UUID pairId, Runnable continuation) {
        Animation animation = animating.get(pairId);
        if (animation != null && animation.held) animation.prepared = continuation;
        else continuation.run();
    }

    void preparePeekProtection() {
        for (Animation animation : animating.values()) {
            if (!animation.held) continue;
            List<PortalEntity> both = animation.event.endpoints;
            var active = PortalPeek.sessions(both.get(0)).stream().filter(peek -> peek.viewReady()
                    && peek.player().isAlive() && !peek.player().isRemoved()
                    && !peek.source().isRemoved() && !peek.target().isRemoved()).toList();
            boolean protect = !active.isEmpty() && animation.event.protectsPeeks();
            for (var endpoint : both)
                endpoint.protectPeekAperture(protect ? PortalClosingAperture.cover(endpoint, active) : null);
            if (protect != animation.protectingPeeks) {
                animation.protectingPeeks = protect;
                Diagnostics.debug("PORTAL_CLOSE_PEEK_GUARD pair={} active={} observers={}", both.get(0).pairId(), protect, active.size());
            }
        }
    }

    private void start(MinecraftServer server, UUID pairId, @Nullable LivingEntity closer, CloseReason reason, boolean held) {
        if (deferred.containsKey(pairId) || animating.containsKey(pairId)) return;
        List<PortalEntity> both = endpoints.pair(pairId).stream()
                .filter(portal -> !portal.isRemoved() && portal.phase() != PortalEntity.PHASE_CLOSING).toList();
        if (both.isEmpty()) return;
        PortalEntity a = both.get(0);
        boolean formed = both.size() == 2 && a.fullyFormed() && both.get(1).fullyFormed()
                && PortalPairService.partner(a) == both.get(1) && PortalPairService.partner(both.get(1)) == a;
        Animation animation = new Animation(new Closing(both, reason, formed, closer), held);
        animating.put(pairId, animation);
        for (PortalEntity endpoint : both) {
            if (endpoint.startClosingAnimation(held)) endpoint.playCloseSound();
        }
        if (!held) commit(server, pairId, animation);
        // Extensions capture the owner input now. Their scope is entered only at full closure.
        PortalLifecycle.post(animation.event);
        Diagnostics.debug("PORTAL_CLOSE_STARTED pair={} reason={} formed={} held={}", pairId, reason, formed, held);
    }

    private void seal(UUID pairId) {
        for (PortalEntity endpoint : endpoints.pair(pairId)) {
            endpoint.sealPairEndpoint();
            owned.remove(endpoint.ownerId(), pairId);
        }
    }

    private void commit(MinecraftServer server, UUID pairId, Animation animation) {
        seal(pairId);
        for (PortalEntity endpoint : animation.event.endpoints) endpoint.commitClosing(animation.event.reason);
        PortalEntity first = animation.event.endpoints.get(0);
        HeldGunDisplays.closed(server.getPlayerList().getPlayer(first.ownerId()), pairId,
                animation.event.reason == CloseReason.INTERFERENCE && !first.isPersonalPassage());
        // Stop only the original request. Its continuation can run inline when the ticket is cancelled.
        cancelPreparation.accept(first.ownerId(), pairId);
        animation.resumePreparation();
    }

    // A paid, single-use trip must not leave a sealed wall until the next animation tick.
    // Settle just its original close, including extension checks and the usual Closed event.
    void finishPersonal(PortalEntity source) {
        UUID pairId = source.pairId();
        Animation animation = animating.get(pairId);
        if (animation == null || !source.isPersonalPassage()
                || animation.event.endpoints.get(0).passage() != source.passage()) return;
        try {
            animation.event.prepareSettlement();
        } finally {
            boolean lost = animation.event.endpoints.stream().anyMatch(PortalEntity::isRemoved);
            finish(new Settlement(pairId, animation, lost));
        }
    }

    private static boolean finished(PortalEntity portal) {
        // A non-persistent endpoint can stop tracking without being removed. It will no
        // longer advance in tickPortals, even if vanilla exposes the same entity again.
        return portal.isRemoved() || portal.closedAnimation()
                || portal.isPersonalPassage() && !PortalPairService.tracked(portal);
    }

    void settleFinished(MinecraftServer server) {
        // A restored close can be the only outstanding work after loading a chunk.
        if (animating.isEmpty()) {
            settleRecovered();
            return;
        }
        List<Settlement> completed = new ArrayList<>();
        for (UUID pairId : List.copyOf(animating.keySet())) {
            Animation animation = animating.get(pairId);
            if (animation == null) continue;
            boolean endpointLost = animation.event.endpoints.stream().anyMatch(PortalEntity::isRemoved);
            if (animation.held && endpointLost) close(server, pairId, null, CloseReason.REMOVED);
            if (!animation.event.endpoints.stream().allMatch(PortalPairClosures::finished)) continue;
            if (animation.held) {
                animation.held = false;
                commit(server, pairId, animation);
            }
            completed.add(new Settlement(pairId, animation, endpointLost));
        }
        for (Settlement settlement : completed) settlement.animation().event.prepareSettlement();
        for (Settlement settlement : completed) finish(settlement);
        settleRecovered();
    }

    private void finish(Settlement settlement) {
        try {
            settle(settlement.animation().event, settlement.endpointLost());
        } finally {
            animating.remove(settlement.pairId(), settlement.animation());
        }
    }

    private void settleRecovered() {
        if (recovered.isEmpty()) return;
        for (UUID pairId : List.copyOf(recovered)) {
            List<PortalEntity> both = endpoints.pair(pairId).stream()
                    .filter(endpoint -> !endpoint.isRemoved() && endpoint.committedClose() != null).toList();
            if (both.isEmpty()) {
                recovered.remove(pairId);
                continue;
            }
            if (!both.stream().allMatch(PortalEntity::closedAnimation)) continue;
            // The durable marker finishes only the animation and unused receipt after restart.
            // The original close authorization, targets, and peek identities are runtime-only.
            try {
                settle(new Closing(both, both.get(0).committedClose(), false, null), false);
            } finally {
                recovered.remove(pairId);
            }
        }
    }

    private static void settle(Closing event, boolean endpointLost) {
        PortalEntity first = event.endpoints.get(0);
        List<PortalPeek.Session> peeks = PortalPeek.sessions(first);
        try {
            boolean sever = !first.isPersonalPassage() && !endpointLost && event.fullyFormed && event.reason != CloseReason.REMOVED
                    && event.reason != CloseReason.CANCELLED;
            if (sever) event.run(() -> {
                new PortalSeverance(event).apply(peeks);
                return null;
            });
            PortalLifecycle.post(new Closed(event));
            Diagnostics.debug("PORTAL_CLOSE_SETTLED pair={} reason={} pairedSeverance={}", first.pairId(), event.reason, sever);
        } finally {
            for (var peek : peeks) {
                var current = PortalPeek.session(peek.player());
                if (current != null && current.id().equals(peek.id())) PortalPeek.end(peek.player());
            }
            for (PortalEntity endpoint : event.endpoints) {
                if (!endpoint.isRemoved()) {
                    if (!endpointLost) endpoint.settledCloseSplash();
                    endpoint.discard();
                }
            }
        }
    }

    private static final class Animation {
        private Closing event;
        private boolean held;
        private boolean protectingPeeks;
        @Nullable private Runnable prepared;

        private Animation(Closing event, boolean held) {
            this.event = event;
            this.held = held;
        }

        private void resumePreparation() {
            Runnable continuation = prepared;
            prepared = null;
            if (continuation != null) continuation.run();
        }
    }

    private record DeferredClose(@Nullable UUID closer, CloseReason reason) {}
    private record Settlement(UUID pairId, Animation animation, boolean endpointLost) {}
}
