package cn.zzydd.mcmod.rick_technology.portal;

import cn.zzydd.mcmod.rick_technology.Diagnostics;
import cn.zzydd.mcmod.rick_technology.api.PortalLifecycle.CloseReason;
import cn.zzydd.mcmod.rick_technology.api.RickTechnologyApi;
import cn.zzydd.mcmod.rick_technology.config.ServerConfig;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import cn.zzydd.mcmod.rick_technology.portal.PortalPlacementService.Placement;
import cn.zzydd.mcmod.rick_technology.registry.ModEntities;
import cn.zzydd.mcmod.rick_technology.util.EntityPortalData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.common.util.ITeleporter;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.UUID;

import static cn.zzydd.mcmod.rick_technology.portal.PortalPlacementRules.*;

/**
 * One temporary green link. The two real endpoints, collision, exit and Forge transfer belong
 * to the base. The offering extension owns eligibility and all consideration for the trip.
 * Use PortalPairService.openPersonal on the server thread, never a synthetic held stack.
 */
public final class PersonalPassage {
    public interface Terms {
        /** Cheap liveness check, including the sponsor. Do not scan inventories here. */
        boolean current();
        /** Read-only. Repeated before creating the pair, entering and at the Forge veto point. */
        boolean permits();
        /** Only after travel vetoes, immediately before removal from the original level.
         * Any reversible hold must be released by cancelled, never by an unrelated pair. */
        boolean reserve(UUID pair);
        /** Both faces have formed. The lifetime begins now. */
        void ready(UUID pair);
        /** Once, after actual placement and before cross-dimension inventory observers. */
        void arrived(UUID pair);
        /** Accepted but unused. No cancellation callback is needed for rejected requests. */
        void cancelled(UUID pair, boolean expired);
    }

    private final UUID pair = UUID.randomUUID();
    private final ServerPlayer player;
    private final ServerLevel from, to;
    private final int duration;
    private final Terms terms;
    private final Placement origin, destination;
    private PortalChunkPreparation preparation;
    private PortalEntity source, target;
    private long deadline;
    private boolean ready, moving, admitted, used, retired;
    private ITeleporter carrier;
    private Vec3 previous;
    private float previousYaw, previousPitch;

    PersonalPassage(ServerPlayer player, ServerLevel to, BlockPos feet, int duration, Terms terms) {
        this.player = player;
        this.from = player.serverLevel();
        this.to = to;
        this.terms = terms;
        this.duration = duration;
        Direction forward = player.getDirection();
        this.origin = vertical(player.blockPosition().relative(forward, 2), forward.getOpposite());
        this.destination = vertical(feet, forward.getOpposite());
    }

    private static Placement vertical(BlockPos feet, Direction normal) {
        return new Placement(Vec3.atBottomCenterOf(feet).add(0, 1.5, 0), normal);
    }

    UUID travellerId() { return player.getUUID(); }
    boolean ready() { return ready && !retired && !used; }
    boolean used() { return used; }
    private long now() { return player.server.overworld().getGameTime(); }

    private boolean current() {
        return player.isAlive() && !player.isSpectator() && !player.isRemoved() && player.level() == from
                && player.server.getPlayerList().getPlayer(travellerId()) == player
                && player.server.getLevel(from.dimension()) == from && player.server.getLevel(to.dimension()) == to
                && player.distanceToSqr(origin.center()) <= 16 * 16 && terms.current();
    }

    private static boolean validSite(ServerLevel level, Placement placement) {
        var center = placement.center();
        return !level.isOutsideBuildHeight(BlockPos.containing(center))
                && withinWorld(level, placement, PortalStyle.GREEN)
                && RickTechnologyApi.isExtremePortalFootprintSafe(center.x, center.z, PortalEntity.BOUNDS_RADIUS + .75);
    }

    private boolean route() {
        return from != to && canFireFrom(player, PortalStyle.GREEN)
                && PortalPairService.allowsSaveRoute(PortalGunTier.RICK, from.dimension().location(), to.dimension().location())
                && ServerConfig.allowsPortalDimensions(PortalGunTier.RICK, from.dimension(), to.dimension())
                && validSite(from, origin) && validSite(to, destination);
    }

    boolean start() {
        try {
            if (!current() || !route() || !loaded(from, origin) || !terms.permits()) return false;
            // The source is next to the buyer. Hold only the requested destination chunks,
            // including warm ones, through the finite lifetime. No saved entity/Forge tickets.
            preparation = new PortalChunkPreparation(player.server, to, List.copyOf(requiredChunks(destination)));
            Diagnostics.debug("PERSONAL_PREPARING pair={} traveller={}", pair, travellerId());
            return true;
        } catch (RuntimeException failure) {
            Diagnostics.error("PERSONAL_PREPARATION_FAILED pair={}", pair, failure);
            if (preparation != null) preparation.cancel();
            return false;
        }
    }

    private static boolean loaded(ServerLevel level, Placement placement) {
        for (var chunk : requiredChunks(placement))
            if (level.getChunkSource().getChunkNow(chunk.x, chunk.z) == null) return false;
        return true;
    }

    private static boolean standing(ServerLevel level, Placement placement) {
        if (!loaded(level, placement)) return false;
        var space = new PortalExitSpace(level, ignored -> false);
        int feet = BlockPos.containing(placement.center().add(0, -1.5, 0)).getY();
        return space.mayFit(placement) && space.standing(placement, feet, level.getMinBuildHeight(),
                level.getMaxBuildHeight(), false) != PortalExitSpace.Fit.BLOCKED;
    }

    private boolean clear() {
        return route() && standing(from, origin) && standing(to, destination)
                && !isInterfered(from, origin, to, destination, false);
    }

    private boolean createPair() {
        if (!clear() || !terms.permits()) return false;
        source = new PortalEntity(ModEntities.PORTAL.get(), from);
        target = new PortalEntity(ModEntities.PORTAL.get(), to);
        source.configure(travellerId(), pair, target.getUUID(), to.dimension().location(),
                PortalStyle.GREEN, origin.normal(), origin.center());
        target.configure(travellerId(), pair, source.getUUID(), from.dimension().location(),
                PortalStyle.GREEN, destination.normal(), destination.center());
        source.attach(this);
        target.attach(this);
        if (!from.addFreshEntity(source) || source.isRemoved() || !to.addFreshEntity(target)
                || !PortalPairService.canCommit(source, target) || !current()) return false;
        // Never enter the held-gun owner index. This operation cannot displace an existing shot.
        long order = OwnedPortalPairs.OpeningOrder.get(player.server).next();
        source.markCommittedPair(order, false);
        target.markCommittedPair(order, false);
        playOpeningSound(from, source.blockPosition());
        playOpeningSound(to, target.blockPosition());
        return true;
    }

    boolean tick() {
        if (retired) return false;
        try {
            if (!current()) return retire(false);
            if (source == null) {
                preparation.tick();
                if (!preparation.future().isDone()) return true;
                if (preparation.future().isCompletedExceptionally() || !createPair()) return retire(false);
            }
            if (!PortalPairService.canCommit(source, target)) return retire(false);
            if (!ready && source.fullyFormed() && target.fullyFormed()) {
                if (!clear() || !terms.permits()) return retire(false);
                ready = true;
                deadline = now() + duration;
                PortalPairService.refreshTransmissionState(source);
                if (!source.transmissionEnabled() || !target.transmissionEnabled()) return retire(false);
                terms.ready(pair);
            }
            if (ready && now() >= deadline) return retire(true);
            return true;
        } catch (RuntimeException failure) {
            Diagnostics.error("PERSONAL_LINK_FAILED pair={}", pair, failure);
            return retire(false);
        }
    }

    boolean accepts(Entity entity, PortalEntity entrance) {
        return ready() && !moving && now() < deadline && entrance == source && entity == player
                && player.level() == from && !player.isPassenger() && !player.isVehicle();
    }

    boolean begin(Entity entity, PortalEntity entrance) {
        if (!accepts(entity, entrance)) return false;
        if (!current() || !clear() || !terms.permits()) return retire(false);
        previous = player.position();
        previousYaw = player.getYRot();
        previousPitch = player.getXRot();
        moving = true;
        return true;
    }

    void bind(ITeleporter carrier) { this.carrier = carrier; }
    boolean awaitingArrival(ServerPlayer traveller) { return moving && player == traveller && !used; }

    boolean permitsTransition(ServerPlayer traveller, ServerLevel level, ITeleporter candidate) {
        if (!moving) return true;
        if (player != traveller || to != level || candidate != carrier || admitted || used || !current()
                || !clear() || player.isVehicle() || player.isPassenger() || !PortalPairService.canCommit(source, target)
                || !terms.permits()) return false;
        admitted = true;
        return terms.reserve(pair);
    }

    void arrived(Entity placed) {
        if (!moving || used || placed != player || placed.level() != to || placed.isRemoved()
                || to.getEntity(player.getUUID()) != player) return;
        used = true;
        // Seal before invoking any extension. A callback cannot send this player back or
        // admit a second traveller while the outer Traversed event is still pending.
        source.sealPairEndpoint();
        target.sealPairEndpoint();
        terms.arrived(pair);
    }

    void finish() {
        try {
            // Forge's addPlayer returns void, even when EntityJoinLevelEvent was vetoed.
            // Repair only that unregistered transfer, through vanilla's own travel checks.
            // A successful passage never takes this path.
            if (!used && admitted && player.level() == to && to.getEntity(travellerId()) != player
                    && player.server.getPlayerList().getPlayer(travellerId()) == player
                    && player.server.getLevel(from.dimension()) == from && player.isAlive()) {
                player.teleportTo(from, previous.x, previous.y, previous.z, previousYaw, previousPitch);
                if (player.level() != from || from.getEntity(travellerId()) != player)
                    Diagnostics.error("PERSONAL_ROLLBACK_REJECTED pair={} player={}", pair, travellerId());
            }
        } finally {
            moving = false;
            carrier = null;
            retire(false);
        }
    }

    void afterTraversal() {
        if (!used) return;
        try {
            PortalPairService.finishPersonal(source);
        } finally {
            // With no remaining exit there may never be another interaction scan to release this lock.
            // A travel observer may already have installed a different one.
            if (target.isRemoved() && EntityPortalData.hasExitLock(player)
                    && target.getUUID().equals(EntityPortalData.exitLock(player)))
                EntityPortalData.removeExitLock(player);
        }
    }

    private boolean retire(boolean expired) {
        if (retired) return false;
        retired = true;
        try {
            if (source != null) {
                PortalPairService.beginClosing(source, null, expired ? CloseReason.EXPIRED : CloseReason.CANCELLED);
                discardUntracked(source);
                if (target != null) discardUntracked(target);
            }
            Diagnostics.debug("PERSONAL_FINISHED pair={} traveller={} used={}", pair, travellerId(), used);
        } finally {
            try { if (!used) terms.cancelled(pair, expired); }
            finally { if (preparation != null) preparation.cancel(); }
        }
        return false;
    }

    private void discardUntracked(PortalEntity endpoint) {
        // A logout or level change may hide a face before beginClosing can collect it.
        // The contract still owns that exact object, never a replacement found by UUID.
        if (endpoint.isRemoved()) return;
        if (endpoint.pairOpeningOrder() == 0 || !PortalPairService.tracked(endpoint)) endpoint.discard();
    }

    void shutdown() {
        retired = true;
        if (preparation != null) preparation.cancel();
    }
}

