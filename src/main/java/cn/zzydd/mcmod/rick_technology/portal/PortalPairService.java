package cn.zzydd.mcmod.rick_technology.portal;

import cn.zzydd.mcmod.rick_technology.snapshot.SnapshotServer;

import cn.zzydd.mcmod.rick_technology.waypoint.PlayerPortalTarget;
import cn.zzydd.mcmod.rick_technology.advancement.ModAdvancements;
import cn.zzydd.mcmod.rick_technology.api.RickTechnologyApi;
import cn.zzydd.mcmod.rick_technology.api.PortalLifecycle;
import cn.zzydd.mcmod.rick_technology.api.PortalLifecycle.*;
import cn.zzydd.mcmod.rick_technology.api.PortalFire;
import cn.zzydd.mcmod.rick_technology.config.ServerConfig;
import cn.zzydd.mcmod.rick_technology.config.ServerConfig.PortalPairLimits;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import cn.zzydd.mcmod.rick_technology.network.OwnedPortalsPacket;
import cn.zzydd.mcmod.rick_technology.world.SubAetherInterference;
import cn.zzydd.mcmod.rick_technology.registry.ModEntities;
import cn.zzydd.mcmod.rick_technology.history.PortalHistoryEntry;
import cn.zzydd.mcmod.rick_technology.history.PortalHistoryStore;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

import static cn.zzydd.mcmod.rick_technology.portal.PortalPlacementRules.*;

public final class PortalPairService {
    private static final Map<MinecraftServer, RuntimeState> STATES = new IdentityHashMap<>();

    public static OpenResult open(ServerPlayer player, ItemStack gunStack, PortalGunItem gun,
                                  PortalGunData.Target target, InteractionHand hand,
                                  Consumer<Boolean> asynchronousResult) {
        return open(new Requested(player, gunStack, gun, target, hand), asynchronousResult);
    }

    public static OpenResult open(Requested request, Consumer<Boolean> asynchronousResult) {
        PortalLifecycle.post(request);
        OpenResult result = request.rejected() ? OpenResult.FAILED
                : request.run(() -> openRequested(request, asynchronousResult));
        if (result != OpenResult.PREPARING) PortalLifecycle.post(new Finished(request, result == OpenResult.OPENED));
        return result;
    }

    /** BTC owns external addresses. Check both ends again after an extension resolves its route. */
    public static boolean allowsSaveRoute(PortalGunTier tier, net.minecraft.resources.ResourceLocation source,
                                          net.minecraft.resources.ResourceLocation target) {
        return tier == PortalGunTier.EVIL_MORTY
                || (!RickTechnologyApi.isExternalDimension(source) && !RickTechnologyApi.isExternalDimension(target));
    }

    private static OpenResult openRequested(Requested request, Consumer<Boolean> asynchronousResult) {
        ServerPlayer player = request.player;
        ItemStack gunStack = request.stack;
        PortalGunItem gun = request.gun;
        PortalGunData.Target target = request.target;
        MinecraftServer server = player.server;
        RuntimeState runtime = state(server);
        if (!runtime.active || isPreparing(player) && !request.emergency) return OpenResult.FAILED;
        ServerLevel sourceLevel = (ServerLevel) player.level();
        ResourceKey<Level> targetKey = ResourceKey.create(Registries.DIMENSION, target.dimension());
        if (!allowsSaveRoute(gun.tier(), sourceLevel.dimension().location(), target.dimension())) {
            return OpenResult.FAILED;
        }
        if (!ServerConfig.allowsPortalDimensions(gun.tier(), sourceLevel.dimension(), targetKey)) {
            return OpenResult.FAILED;
        }

        var initial = PortalLifecycle.post(new InitialPlacement(request,
                PortalPlacementService.source(player, PlayerPortalTarget.distance(player)),
                PortalPlacementService.terminal(player, target)));
        var sourcePlacement = initial.source;
        var targetPlacement = initial.destination;
        PortalStyle style = PortalStyle.fromTier(gun.tier());
        if (!canFireFrom(player, style)
                || !withinWorld(sourceLevel, sourcePlacement, style)) {
            return OpenResult.FAILED;
        }

        double portalFootprintRadius = PortalEntity.BOUNDS_RADIUS + 0.75;
        if (!RickTechnologyApi.isExtremePortalFootprintSafe(
                sourcePlacement.center().x, sourcePlacement.center().z, portalFootprintRadius)
                || !RickTechnologyApi.isExtremePortalFootprintSafe(
                targetPlacement.center().x, targetPlacement.center().z,
                portalFootprintRadius)) {
            return OpenResult.FAILED;
        }

        if (request.emergency) {
            // The request has a real carried gun, accepted route and valid entrance. Close the
            // old rescue even if destination preparation or final placement afterwards fails.
            if (!ownsExactStack(player, gunStack) || gunStack.getItem() != gun
                    || !canPay(request, PortalLifecycle.account(gunStack))) return OpenResult.FAILED;
            replaceEmergency(runtime, player);
            PortalLifecycle.post(new EmergencyAccepted(request));
        }

        ServerLevel targetLevel = server.getLevel(targetKey);
        if (targetLevel == null) {
            // The target dimension is not loaded yet (for example an external save
            // that still has to be mounted). Let the extension prepare it in the
            // background while the entrance portal plays its opening animation.
            CompletableFuture<Boolean> dimensionPreparation =
                    RickTechnologyApi.prepareExternalDimension(server, target.dimension());
            if (dimensionPreparation == null) return OpenResult.FAILED;
            return preparePending(request, asynchronousResult,
                    sourceLevel, targetKey, sourcePlacement, targetPlacement, style,
                    dimensionPreparation, null);
        }
        if (!withinWorld(targetLevel, targetPlacement, style)) {
            return OpenResult.FAILED;
        }

        List<ChunkPos> missingTargetChunks = missingChunks(targetLevel, targetPlacement);
        if (!missingTargetChunks.isEmpty()) {
            PortalChunkPreparation chunkPreparation = new PortalChunkPreparation(
                    server, targetLevel, missingTargetChunks);
            return preparePending(request, asynchronousResult,
                    sourceLevel, targetKey, sourcePlacement, targetPlacement, style,
                    chunkPreparation.future(), chunkPreparation);
        }

        return ready(request, sourcePlacement, targetPlacement, sourceLevel, targetLevel, style, null)
                ? OpenResult.OPENED : OpenResult.FAILED;
    }

    /**
     * Entrance-first preparation shared by both async paths: the entrance portal is
     * created immediately with its opening animation while a background preparation
     * (remote chunk generation or external-save mounting) completes. The terminal
     * portal is created, resources are deducted and transmission is enabled only
     * after the preparation succeeded and the request is still valid.
     */
    private static OpenResult preparePending(Requested request, Consumer<Boolean> asynchronousResult,
                                             ServerLevel sourceLevel, ResourceKey<Level> targetKey,
                                             PortalPlacementService.Placement source, PortalPlacementService.Placement destination,
                                             PortalStyle style, CompletableFuture<?> preparation,
                                             @Nullable PortalChunkPreparation chunkPreparation) {
        ServerPlayer player = request.player;
        RuntimeState runtime = state(player.server);
        Vec3 center = source.center();
        if (SubAetherInterference.strengthAt(sourceLevel, center.x, center.y, center.z)
                .blocks(request.gun.tier().bypassesInterference())) {
            cn.zzydd.mcmod.rick_technology.network.GunScreenPacket.reject(player,request.stack,PortalLifecycle.ScreenBlock.JAMMED);
            if (chunkPreparation != null) chunkPreparation.cancel();
            return OpenResult.FAILED;
        }
        PendingPair pair = createPendingPair(request, source, sourceLevel, style);
        if (pair == null) {
            if (chunkPreparation != null) chunkPreparation.cancel();
            return OpenResult.FAILED;
        }
        // Cancellation belongs only to this request. A second mod can be awaiting the same mount.
        CompletableFuture<?> wait = chunkPreparation != null ? preparation.copy()
                : preparation.thenComposeAsync(mounted -> {
                    if (Boolean.FALSE.equals(mounted) || !isCurrent(player.server, runtime)
                            || !canContinue(pair.sourcePortal())) {
                        return CompletableFuture.completedFuture(false);
                    }
                    // Newly mounted saves may still lack their arrival chunks. Keep the same
                    // entrance, shot snapshot and cancellation owner throughout both waits.
                    ServerLevel to = player.server.getLevel(targetKey);
                    if (to == null) return CompletableFuture.completedFuture(false);
                    var missing = missingChunks(to, destination);
                    if (missing.isEmpty()) return CompletableFuture.completedFuture(true);
                    var arrival = new PortalChunkPreparation(player.server, to, missing);
                    runtime.chunkPreparationByPair.put(request.id, arrival);
                    return arrival.future().thenApply(ignored -> true);
                }, player.server);
        var pending = new PendingOpen(request, wait);
        runtime.pendingOpenByOwner.put(player.getUUID(), pending);
        runtime.owned.waiting(pair.sourcePortal(), request.emergency);
        cn.zzydd.mcmod.rick_technology.network.HeldGunDisplays.waiting(request);
        if (chunkPreparation != null) runtime.chunkPreparationByPair.put(request.id, chunkPreparation);
        player.getCooldowns().addCooldown(request.stack.getItem(), 10);
        cn.zzydd.mcmod.rick_technology.network.GunScreenPacket.opened(player,request.stack);
        wait.whenComplete((value, error) -> player.server.execute(() -> runtime.closures.afterHold(request.id, () -> {
            boolean opened = false;
            try {
                if (!isCurrent(player.server, runtime)) return;
                if (runtime.pendingOpenByOwner.get(player.getUUID()) == pending
                        && error == null && !Boolean.FALSE.equals(value)) {
                    opened = request.run(() -> resumePending(request, pair, sourceLevel, targetKey, source, destination, style));
                }
            } finally {
                if (isCurrent(player.server, runtime)) {
                    // Retain request ownership while extension validation runs. A nested newer
                    // intent can still cancel this entrance before committing a different pair.
                    boolean current = runtime.pendingOpenByOwner.remove(player.getUUID(), pending);
                    if (!opened) cancelPendingPair(pair);
                    // The request alone owns these temporary tickets, including when completion
                    // and cancellation converge during this continuation.
                    var job = runtime.chunkPreparationByPair.remove(request.id);
                    if (job != null) job.releaseTickets();
                    PortalLifecycle.post(new Finished(request, opened));
                    if (player.server.getPlayerList().getPlayer(player.getUUID()) == player) {
                        // A cancelled entrance must not replace the restored page with a late failure reply.
                        cn.zzydd.mcmod.rick_technology.network.GunScreenPacket.finishReply(!current || wait.isCancelled(),asynchronousResult,opened,
                                preparationMessage(error,targetKey));
                    }
                }
            }
        })));
        return OpenResult.PREPARING;
    }

    // A world provider can complete with Minecraft's localized failure. Deliver its reason only
    // through the original request callback, after retracting the waiting entrance.
    private static net.minecraft.network.chat.Component preparationMessage(Throwable error, ResourceKey<Level> target) {
        if (error == null) return null;
        while (error instanceof java.util.concurrent.CompletionException && error.getCause()!=null) error=error.getCause();
        if (error instanceof net.minecraft.commands.CommandRuntimeException reported) return reported.getComponent();
        if (!RickTechnologyApi.isExternalDimension(target.location())) return null;
        return net.minecraft.network.chat.Component.translatable(error instanceof java.util.concurrent.TimeoutException
                ? "message.rick_technology.exit_chunk_timeout" : "message.rick_technology.exit_chunk_failed",target.location().toString());
    }

    private static List<ChunkPos> missingChunks(ServerLevel level, PortalPlacementService.Placement destination) {
        return requiredChunks(destination).stream()
                .filter(chunk -> level.getChunkSource().getChunkNow(chunk.x, chunk.z) == null).toList();
    }

    private static boolean resumePending(Requested request, PendingPair pair, ServerLevel from, ResourceKey<Level> key,
            PortalPlacementService.Placement source, PortalPlacementService.Placement destination, PortalStyle style) {
        ServerPlayer player = request.player;
        if (player.server.getPlayerList().getPlayer(player.getUUID()) != player || !player.isAlive() || player.level() != from
                || !ownsExactStack(player, request.stack) || request.stack.getItem() != request.gun
                || !canContinue(pair.sourcePortal())) return false;
        var validation = PortalLifecycle.post(new PortalFire.Revalidate(request,
                PlayerPortalTarget.target(player, request.stack, from.dimension().location())));
        ServerLevel to = player.server.getLevel(key);
        return request.selected.equals(validation.current) && to != null
                && ready(request, source, destination, from, to, style, pair);
    }

    private static boolean ready(Requested request, PortalPlacementService.Placement source,
            PortalPlacementService.Placement destination, ServerLevel from, ServerLevel to,
            PortalStyle style, @Nullable PendingPair pending) {
        var resolved = PortalLifecycle.post(new PreparingDestination(request, from, to, source, destination, pending != null));
        Account account = PortalLifecycle.account(request.stack);
        if (resolved.rejected() || !resolved.target.dimension().equals(to.dimension().location())
                || !canPay(request, account)
                || !withinWorld(to, resolved.destination, style)) return false;
        if (isInterfered(from, source, to, resolved.destination, request.gun.tier().bypassesInterference())) {
            cn.zzydd.mcmod.rick_technology.network.GunScreenPacket.reject(request.player,request.stack,PortalLifecycle.ScreenBlock.JAMMED);
            return false;
        }
        return pending == null ? createPair(request, account, resolved.target, source, resolved.destination, from, to, style)
                : completePendingPair(request, account, pending, to, resolved.destination, style);
    }

    private static boolean canPay(Requested request, Account account) {
        return account.availableEnergy(request.stack) >= request.gun.tier().defaultOpenEnergyCost()
                && account.availableFluid(request.stack) > 0;
    }

    private static boolean canContinue(PortalEntity portal) {
        return !portal.isRemoved() && !portal.pairSealed() && portal.acceptsPassagePhase();
    }

    /** Called only after native target tickets succeeded. The same boundary protects both opening paths. */
    private static boolean addDestination(Requested request, ServerLevel level, PortalEntity portal,
            ServerLevel from, PortalPlacementService.Placement source, PortalStyle style) {
        var ticketed = PortalLifecycle.post(new TicketedDestination(request, portal));
        if (ticketed.rejected()) return false;
        var corrected = ticketed.placement;
        if (!corrected.center().equals(portal.position())) {
            if (corrected.normal() != portal.normal() || !withinWorld(level, corrected, style)) return false;
            if (corrected.center().x != portal.getX() || corrected.center().z != portal.getZ()) {
                // A ticketed destination may only use the exact, footprint-preserving inner face.
                var centered = new PortalPlacementService.Placement(
                        new net.minecraft.world.phys.Vec3(portal.getX(), corrected.center().y, portal.getZ()), portal.normal());
                if (!corrected.equals(PortalPlacementService.atInnerWall(centered))) return false;
            }
            if (isInterfered(from, source, level, corrected, request.gun.tier().bypassesInterference())) {
                cn.zzydd.mcmod.rick_technology.network.GunScreenPacket.reject(request.player,request.stack,PortalLifecycle.ScreenBlock.JAMMED);
                return false;
            }
            portal.setPos(corrected.center().x, corrected.center().y, corrected.center().z);
        }
        return level.addFreshEntity(portal);
    }

    private static boolean ownsExactStack(ServerPlayer player, ItemStack expected) {
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            if (player.getInventory().getItem(slot) == expected) return true;
        }
        return false;
    }

    @Nullable
    private static PendingPair createPendingPair(
            Requested request,
            PortalPlacementService.Placement sourcePlacement,
            ServerLevel sourceLevel, PortalStyle style) {
        ServerPlayer player = request.player;
        PortalGunData.Target target = request.target;
        PortalEntity sourcePortal = new PortalEntity(ModEntities.PORTAL.get(), sourceLevel);
        UUID pairId = request.id;
        // The partner UUID is generated later, when the terminal portal is created
        // after the background preparation finished. Configure a placeholder now;
        // completePendingPair links both sides before the pair becomes active.
        sourcePortal.configure(player.getUUID(), pairId, UUID.randomUUID(), target.dimension(),
                style, sourcePlacement.normal(), sourcePlacement.center());
        sourcePortal.setShotSettings(request.settings);
        sourcePortal.setAwaitingPartner(true);
        // The client must already recognize this as the owner's rescue entrance while the
        // destination is mounting, before admission becomes possible at pair commit.
        if (request.emergency) sourcePortal.armEmergencyEntrance();

        if (!sourcePortal.acquireChunkTickets()) return null;
        if (!sourceLevel.addFreshEntity(sourcePortal) || !canContinue(sourcePortal)) {
            sourcePortal.releaseTicket();
            return null;
        }
        SnapshotServer.entrance(request,sourcePortal);
        SnapshotServer.staged(player,sourcePortal);
        PortalVisuals.fired(request, sourcePortal);
        playOpeningSound(sourceLevel, sourcePortal.blockPosition());
        return new PendingPair(sourcePortal,
                PortalHistoryEntry.opened(pairId, sourceLevel.dimension().location(), sourcePlacement, target, style));
    }

    private static boolean completePendingPair(
            Requested request, Account account, PendingPair pendingPair, ServerLevel targetLevel,
            PortalPlacementService.Placement destination, PortalStyle style) {
        ServerPlayer player = request.player;
        PortalEntity sourcePortal = pendingPair.sourcePortal();
        if (!canContinue(sourcePortal)) return false;
        PortalEntity targetPortal = new PortalEntity(ModEntities.PORTAL.get(), targetLevel);
        targetPortal.configure(player.getUUID(), request.id, sourcePortal.getUUID(),
                sourcePortal.level().dimension().location(), style,
                destination.normal(), destination.center());
        targetPortal.setShotSettings(request.settings);
        sourcePortal.setPartner(targetPortal.getUUID(), targetLevel.dimension().location());
        if (!targetPortal.acquireChunkTickets()) return false;
        if (!addDestination(request, targetLevel, targetPortal, (ServerLevel)sourcePortal.level(),
                new PortalPlacementService.Placement(sourcePortal.position(), sourcePortal.normal()), style)) {
            targetPortal.releaseTicket();
            return false;
        }
        if (!canCommit(sourcePortal, targetPortal)) {
            targetPortal.discard();
            return false;
        }

        sourcePortal.setAwaitingPartner(false);
        commit(request, account, style, sourcePortal, targetPortal, pendingPair.historyEntry(),true);
        playOpeningSound(targetLevel, targetPortal.blockPosition());
        return true;
    }

    private static void cancelPendingPair(PendingPair pendingPair) {
        PortalEntity sourcePortal = pendingPair.sourcePortal();
        sourcePortal.setAwaitingPartner(false);
        if (!sourcePortal.isRemoved() && sourcePortal.acceptsPassagePhase()) {
            beginClosing(sourcePortal, null, CloseReason.CANCELLED);
        }
    }

    private static boolean canCommit(PortalEntity source, PortalEntity destination) {
        return canContinue(source) && canContinue(destination)
                && partner(source) == destination && partner(destination) == source;
    }

    private static boolean createPair(Requested request, Account account,
                                      PortalGunData.Target target,
                                      PortalPlacementService.Placement sourcePlacement,
                                      PortalPlacementService.Placement targetPlacement,
                                      ServerLevel sourceLevel, ServerLevel targetLevel, PortalStyle style) {
        ServerPlayer player = request.player;
        PortalGunItem gun = request.gun;
        if (!canFireFrom(player, style)
                || !ServerConfig.allowsPortalDimensions(gun.tier(), sourceLevel.dimension(), targetLevel.dimension())
                || !withinWorld(sourceLevel, sourcePlacement, style)
                || !withinWorld(targetLevel, targetPlacement, style)) {
            return false;
        }

        PortalEntity sourcePortal = new PortalEntity(ModEntities.PORTAL.get(), sourceLevel);
        PortalEntity targetPortal = new PortalEntity(ModEntities.PORTAL.get(), targetLevel);
        UUID pairId = request.id;
        sourcePortal.configure(player.getUUID(), pairId, targetPortal.getUUID(), target.dimension(),
                style, sourcePlacement.normal(), sourcePlacement.center());
        sourcePortal.setShotSettings(request.settings);
        targetPortal.configure(player.getUUID(), pairId, sourcePortal.getUUID(), sourceLevel.dimension().location(),
                style, targetPlacement.normal(), targetPlacement.center());
        targetPortal.setShotSettings(request.settings);

        if (!sourcePortal.acquireChunkTickets() || !targetPortal.acquireChunkTickets()) {
            sourcePortal.releaseTicket();
            targetPortal.releaseTicket();
            return false;
        }

        boolean sourceAdded = sourceLevel.addFreshEntity(sourcePortal);
        boolean targetAdded = sourceAdded && canContinue(sourcePortal)
                && addDestination(request, targetLevel, targetPortal, sourceLevel, sourcePlacement, style);
        if (!targetAdded || !canCommit(sourcePortal, targetPortal)) {
            if (sourceAdded) sourcePortal.discard(); else sourcePortal.releaseTicket();
            if (targetAdded) targetPortal.discard(); else targetPortal.releaseTicket();
            return false;
        }

        SnapshotServer.entrance(request,sourcePortal);
        commit(request, account, style, sourcePortal, targetPortal,
                PortalHistoryEntry.opened(pairId, sourceLevel.dimension().location(), sourcePlacement, target, style),false);
        PortalVisuals.fired(request, sourcePortal);
        playOpeningSound(sourceLevel, sourcePortal.blockPosition());
        playOpeningSound(targetLevel, targetPortal.blockPosition());
        return true;
    }

    private static void commit(Requested request, Account account, PortalStyle style, PortalEntity source,
                               PortalEntity destination, PortalHistoryEntry history,boolean staged) {
        ServerPlayer player = request.player;
        Receipt receipt = account.debit(request);
        RuntimeState runtime = state(player.server);
        long order = OwnedPortalPairs.OpeningOrder.get(player.server).next();
        source.markCommittedPair(order, request.emergency);
        destination.markCommittedPair(order, request.emergency);
        runtime.owned.committed(source, destination);
        PortalLifecycle.post(new Charged(request, receipt));
        PortalHistoryStore.record(player, PortalLifecycle.post(new RecordingHistory(request, history)).entry);
        SnapshotServer.committed(player,source,staged);
        if (request.emergency) source.armEmergencyEntrance();
        PortalLifecycle.post(new Ready(request, source, destination));
        // Charge, link, and extension policies are settled. A cold entrance can already be
        // fully visible while its just-created destination is still in the muzzle-flight phase.
        refreshTransmissionState(source);
        if (!request.emergency) trimColor(player.server, runtime, player.getUUID(), style,
                ServerConfig.portalPairLimits());
        ResourceLocation deployment = account.deploymentIcon(request, source);
        if (deployment != null) {
            source.markSpecialtyDisplay();
            destination.markSpecialtyDisplay();
        }
        cn.zzydd.mcmod.rick_technology.network.HeldGunDisplays.committed(request,source,deployment);
        cn.zzydd.mcmod.rick_technology.Diagnostics.debug("PORTAL_SHOT_SETTINGS pair={} style={} settings={}",
                source.pairId(), style, request.settings);
        ModAdvancements.grant(player, switch (style) {
            case BLUE -> ModAdvancements.SPACE_TELEPORTATION;
            case GREEN -> ModAdvancements.INTERDIMENSIONAL_TELEPORTATION;
            case YELLOW -> ModAdvancements.SEASON_5_EPISODE_10;
        });
    }

    public static void closeInterferedPortals(Level level, Vec3 center, double radius) {
        closeInterferedPortals(level, center, radius, false);
    }

    public static void closeInterferedPortals(Level level, Vec3 center, double radius, boolean blocksAllPortalGuns) {
        if (!(level instanceof ServerLevel serverLevel)) return;
        RuntimeState runtime = STATES.get(serverLevel.getServer());
        if (runtime == null || !runtime.active) return;
        double radiusSquared = radius * radius;
        for (PortalEntity portal : runtime.endpoints.inLevel(serverLevel)) {
            if ((!blocksAllPortalGuns && portal.style() == PortalStyle.YELLOW)
                    || portal.position().distanceToSqr(center) > radiusSquared) continue;
            beginClosing(portal, null, CloseReason.INTERFERENCE);
        }
    }

    public static void registerLoaded(PortalEntity portal) {
        if (!(portal.level() instanceof ServerLevel level)) return;
        RuntimeState runtime = state(level.getServer());
        if (!runtime.active || !runtime.endpoints.add(level, portal)) return;
        if (portal.legacyClosing()) {
            // LEGACY_1_0_1_MIGRATION: retire only this old pair's outstanding receipt.
            PortalLifecycle.post(new Closed(new Closing(List.of(portal), CloseReason.LEGACY_1_0_1_MIGRATION, false, null)));
            return;
        }
        if (portal.phase() == PortalEntity.PHASE_CLOSING) {
            runtime.closures.restore(portal);
            return;
        }
        PortalEntity other = partner(portal);
        if (portal.pairSealed() || other != null && other.pairSealed()) {
            CloseReason reason = portal.pairOpeningOrder() == 0 ? CloseReason.CANCELLED : CloseReason.REPLACED;
            runtime.closures.defer(portal.pairId(), null, reason);
            return;
        }
        if (SubAetherInterference.blocks(level, portal.getX(), portal.getY(), portal.getZ(),
                portal.style() == PortalStyle.YELLOW)) {
            beginClosing(portal, null, CloseReason.INTERFERENCE);
            return;
        }
        // Both actual entities must return before any saved pair can enter the owner index.
        // In particular the beta2 emergency flag was saved on the entrance only.
        if (other == null || !portal.pairId().equals(other.pairId()) || !portal.ownerId().equals(other.ownerId())
                || portal.style() != other.style() || portal.pairOpeningOrder() == 0 || other.pairOpeningOrder() == 0
                || !canCommit(portal, other)) return;
        long order = Math.min(portal.pairOpeningOrder(), other.pairOpeningOrder());
        boolean emergency = portal.isEmergencyPair() || other.isEmergencyPair();
        portal.markCommittedPair(order, emergency);
        other.markCommittedPair(order, emergency);
        if (order > 0 && level.getServer().overworld() != null)
            OwnedPortalPairs.OpeningOrder.get(level.getServer()).observe(order);
        runtime.owned.committed(portal, other);
        if (emergency) {
            var rescues = runtime.owned.candidates(portal.ownerId()).stream()
                    .filter(pair -> pair.emergency() && !pair.pending()).toList();
            for (int i = 0; i < rescues.size() - 1; i++)
                runtime.closures.defer(rescues.get(i).id(), null, CloseReason.REPLACED);
        } else {
            runtime.restoredOwners.add(portal.ownerId());
        }
    }

    /** Returns only portals from the small set of chunk buckets touched by an entity's swept bounds. */
    public static List<PortalEntity> nearbyPortals(ServerLevel level, AABB sweptBounds) {
        RuntimeState runtime = STATES.get(level.getServer());
        return runtime == null || !runtime.active ? List.of() : runtime.endpoints.nearby(level, sweptBounds.inflate(.6));
    }

    public static boolean hasLoadedPortals(ServerLevel level) {
        RuntimeState runtime = STATES.get(level.getServer());
        return runtime != null && runtime.active && runtime.endpoints.hasLoadedPortals(level);
    }

    /** BTC retains an external save while any of its worlds has a yellow endpoint, through its closing animation. */
    public static boolean hasLoadedYellowPortalEndpoints(ServerLevel level) {
        RuntimeState runtime = STATES.get(level.getServer());
        return runtime != null && runtime.active && runtime.endpoints.hasLoadedYellowPortalEndpoints(level);
    }

    /** Chunk keys that currently contain at least one portal endpoint in the given level. */
    public static Set<Long> loadedPortalChunkKeys(ServerLevel level) {
        RuntimeState runtime = STATES.get(level.getServer());
        return runtime == null || !runtime.active ? Set.of() : runtime.endpoints.loadedChunkKeys(level);
    }

    /**
     * Min/max Y of the live portal endpoints in the given chunk, or null if the
     * chunk currently holds none. Lets the level-tick interaction scan restrict
     * its entity query to a small vertical band around the doors instead of the
     * whole column height.
     */
    @Nullable
    public static int[] portalYBounds(ServerLevel level, long chunkKey) {
        RuntimeState runtime = STATES.get(level.getServer());
        return runtime == null || !runtime.active ? null : runtime.endpoints.yBounds(level, chunkKey);
    }

    /** The soonest natural expiry of an ordinary green pair owned by this player. */
    public static int remainingLifetime(ServerPlayer player) {
        RuntimeState runtime = STATES.get(player.server);
        return runtime == null || !runtime.active ? 0 : runtime.owned.greenRemaining(player.getUUID());
    }

    public static int aimedLifetime(ServerPlayer player, UUID pair) {
        RuntimeState runtime = STATES.get(player.server);
        if (runtime == null || !runtime.active || !hasGreenGun(player)) return 0;
        return runtime.owned.aimedLifetime(player, pair);
    }

    private static boolean hasGreenGun(ServerPlayer player) {
        return player.getMainHandItem().getItem() instanceof PortalGunItem main && main.tier() == PortalGunTier.RICK
                || player.getOffhandItem().getItem() instanceof PortalGunItem off && off.tier() == PortalGunTier.RICK;
    }

    public static List<OwnedPortalsPacket.Pair> ownedPairs(ServerPlayer player) {
        RuntimeState runtime = STATES.get(player.server);
        return runtime == null || !runtime.active ? List.of() : runtime.owned.snapshot(player);
    }

    public static long ownedRevision(ServerPlayer player) {
        RuntimeState runtime = STATES.get(player.server);
        return runtime == null || !runtime.active ? 0L : runtime.owned.revision(player.getUUID());
    }

    public static boolean isPreparing(ServerPlayer player) {
        RuntimeState runtime = STATES.get(player.server);
        return runtime != null && runtime.active && runtime.pendingOpenByOwner.containsKey(player.getUUID());
    }

    public static void cancelRequest(ServerPlayer player) {
        RuntimeState runtime = STATES.get(player.server);
        if (runtime == null || !runtime.active) return;
        PendingOpen pending = runtime.pendingOpenByOwner.get(player.getUUID());
        if (pending != null) beginClosing(player.server, pending.request().id, null, CloseReason.CANCELLED);
    }

    public static void personalLimits(ServerPlayer player, int blue, int green, int yellow) {
        RuntimeState runtime = state(player.server);
        if (!runtime.active) return;
        runtime.owned.personalLimits(player.getUUID(), blue, green, yellow);
        trimOwner(player.server, runtime, player.getUUID(), ServerConfig.portalPairLimits());
    }

    public static void applyConfiguredLimits(MinecraftServer server) {
        RuntimeState runtime = STATES.get(server);
        if (runtime == null || !runtime.active) return;
        PortalPairLimits configured = ServerConfig.portalPairLimits();
        for (UUID ownerId : runtime.owned.owners()) trimOwner(server, runtime, ownerId, configured);
    }

    private static void trimOwner(MinecraftServer server, RuntimeState runtime, UUID ownerId, PortalPairLimits configured) {
        for (PortalStyle style : PortalStyle.values()) trimColor(server, runtime, ownerId, style, configured);
    }

    private static void trimColor(MinecraftServer server, RuntimeState runtime, UUID ownerId, PortalStyle style,
                                  PortalPairLimits configured) {
        List<UUID> excess = runtime.owned.excess(ownerId, style, configured);
        if (excess.isEmpty()) return;
        cn.zzydd.mcmod.rick_technology.Diagnostics.debug("PORTAL_PAIR_LIMIT owner={} style={} limit={} retiring={}",
                ownerId, style, runtime.owned.effectiveLimit(ownerId, style, configured), excess);
        var closer = server.getPlayerList().getPlayer(ownerId);
        for (UUID pairId : excess) beginClosing(server, pairId, closer, CloseReason.REPLACED);
    }

    @Nullable
    public static PortalEntity partner(PortalEntity portal) {
        if (!(portal.level() instanceof ServerLevel currentLevel)) return null;
        return endpoint(currentLevel.getServer(),portal.partnerDimension(),portal.partnerId());
    }

    @Nullable static PortalEntity endpoint(MinecraftServer server, ResourceLocation dimension, UUID id) {
        RuntimeState runtime = STATES.get(server);
        return runtime == null ? null : runtime.endpoints.endpoint(dimension, id);
    }

    /**
     * Drives the server-side lifecycle of every registered portal once per server
     * tick. On 1.20.1 an endpoint whose extreme chunk is not fully loaded is never
     * entity-ticked, which would freeze the portal in its OPENING phase (invisible
     * and transmission-disabled => wall). Driving lifecycle here instead of the
     * entity tick keeps portals working regardless of the target chunk state.
     * Pending chunk preparations are also ticked here: their tickets start
     * generation, while tick() only observes completed FULL chunks and therefore
     * never waits on the server thread.
     */
    public static void tickPortals(MinecraftServer server) {
        RuntimeState runtime = STATES.get(server);
        if (runtime == null || !runtime.active) return;
        runtime.closures.finishDeferred(server);
        runtime.closures.releaseUnavailable(server);
        if (!runtime.restoredOwners.isEmpty()) {
            Set<UUID> restored = Set.copyOf(runtime.restoredOwners);
            runtime.restoredOwners.clear();
            PortalPairLimits configured = ServerConfig.portalPairLimits();
            for (UUID ownerId : restored) trimOwner(server, runtime, ownerId, configured);
        }
        for (PendingOpen pending : List.copyOf(runtime.pendingOpenByOwner.values())) {
            var r = pending.request();
            if (server.getPlayerList().getPlayer(r.player.getUUID()) != r.player || !r.player.isAlive()
                    || !ownsExactStack(r.player, r.stack))
                beginClosing(server, r.id, null, CloseReason.CANCELLED);
        }
        for (PortalChunkPreparation pending : List.copyOf(runtime.chunkPreparationByPair.values())) {
            pending.tick();
        }
        runtime.closures.preparePeekProtection();
        for (PortalEntity portal : runtime.endpoints.loaded()) {
            portal.tickServerLifecycle();
        }
        runtime.closures.settleFinished(server);
    }

    static boolean settlesClosure(PortalEntity portal) {
        if (!(portal.level() instanceof ServerLevel level)) return false;
        RuntimeState runtime = STATES.get(level.getServer());
        return runtime != null && runtime.closures.tracks(portal.pairId());
    }

    public static void refreshTransmissionState(PortalEntity portal) {
        PortalTeleportService.refreshTransmissionState(portal);
    }

    static void destroying(PortalEntity portal) {
        if (portal.legacyClosing() || !portal.acceptsPassagePhase()) return;
        beginClosing(portal, null, CloseReason.REMOVED);
    }

    public static void unregister(PortalEntity portal) {
        if (!(portal.level() instanceof ServerLevel level)) return;
        RuntimeState runtime = STATES.get(level.getServer());
        if (runtime == null || !runtime.endpoints.remove(level, portal)) return;
        runtime.owned.remove(portal.ownerId(), portal.pairId());
        cancelPairPreparation(runtime, portal.ownerId(), portal.pairId());
    }

    public static void closeOwned(ServerPlayer player, @Nullable LivingEntity closer) {
        closeNewest(player, closer, CloseReason.CANCELLED);
    }

    /** The owner input packet is the only path that authorizes weapon closing. */
    public static void closeByOwnerInput(ServerPlayer player) {
        closeNewest(player, player, CloseReason.OWNER);
    }

    private static void closeNewest(ServerPlayer player, @Nullable LivingEntity closer, CloseReason reason) {
        RuntimeState runtime = STATES.get(player.server);
        if (runtime == null || !runtime.active) return;
        var candidates = runtime.owned.candidates(player.getUUID());
        if (!candidates.isEmpty())
            beginClosing(player.server, candidates.get(candidates.size() - 1).id(), closer, reason);
    }

    public static void closeByOwnerInput(ServerPlayer player, UUID pairId) {
        RuntimeState runtime = STATES.get(player.server);
        if (runtime != null && runtime.active && runtime.owned.isCandidate(player.getUUID(), pairId))
            beginClosing(player.server, pairId, player, CloseReason.OWNER);
    }

    public static void closeAllByOwnerInput(ServerPlayer player) {
        RuntimeState runtime = STATES.get(player.server);
        if (runtime == null || !runtime.active) return;
        List<UUID> snapshot = runtime.owned.candidates(player.getUUID()).stream()
                .map(OwnedPortalPairs.Pair::id).toList();
        runtime.closures.close(player.server, snapshot, player, CloseReason.OWNER);
    }

    public static void holdCloseByOwnerInput(ServerPlayer player, @Nullable UUID pairId, boolean all) {
        RuntimeState runtime = STATES.get(player.server);
        if (runtime == null || !runtime.active || !player.isAlive()) return;
        UUID owner = player.getUUID();
        List<UUID> snapshot = all ? runtime.owned.candidates(owner).stream().map(OwnedPortalPairs.Pair::id).toList()
                : pairId != null && runtime.owned.isCandidate(owner, pairId) ? List.of(pairId) : List.of();
        runtime.closures.hold(player, snapshot);
    }

    public static void releaseCloseByOwnerInput(ServerPlayer player) {
        RuntimeState runtime = STATES.get(player.server);
        if (runtime != null && runtime.active) runtime.closures.release(player.getUUID());
    }

    private static void replaceEmergency(RuntimeState runtime, ServerPlayer player) {
        for (var pair : runtime.owned.candidates(player.getUUID())) {
            if (!pair.emergency() || pair.pending()) continue;
            runtime.closures.defer(pair.id(), player.getUUID(), CloseReason.REPLACED);
            cn.zzydd.mcmod.rick_technology.Diagnostics.debug("PORTAL_EMERGENCY_SEALED owner={} pair={}",
                    player.getUUID(), pair.id());
        }
        cancelRequest(player);
    }

    public static void beginClosing(PortalEntity portal, @Nullable LivingEntity closer) {
        beginClosing(portal, closer, CloseReason.CANCELLED);
    }

    public static void beginClosing(PortalEntity portal, @Nullable LivingEntity closer, CloseReason reason) {
        if (!(portal.level() instanceof ServerLevel level)) return;
        beginClosing(level.getServer(), portal.pairId(), closer, reason);
    }

    private static void beginClosing(MinecraftServer server, UUID pairId, @Nullable LivingEntity closer, CloseReason reason) {
        RuntimeState runtime = STATES.get(server);
        if (runtime != null && runtime.active) runtime.closures.close(server, pairId, closer, reason);
    }

    private static void cancelPairPreparation(RuntimeState runtime, UUID owner, UUID pairId) {
        PendingOpen pending = runtime.pendingOpenByOwner.get(owner);
        if (pending != null && pending.request().id.equals(pairId)) {
            runtime.pendingOpenByOwner.remove(owner, pending);
            pending.completion().cancel(false);
        }
        PortalChunkPreparation preparation = runtime.chunkPreparationByPair.remove(pairId);
        if (preparation != null) preparation.cancel();
    }

    public static void beginServerShutdown(MinecraftServer server) {
        RuntimeState runtime = STATES.get(server);
        if (runtime == null) return;
        runtime.closures.finishDeferred(server);
        runtime.closures.releaseForShutdown();
        for (PendingOpen pending : List.copyOf(runtime.pendingOpenByOwner.values()))
            beginClosing(server, pending.request().id, null, CloseReason.CANCELLED);
        runtime.active = false;
        for (PendingOpen pending : List.copyOf(runtime.pendingOpenByOwner.values())) pending.completion().cancel(false);
        for (PortalChunkPreparation pending : List.copyOf(runtime.chunkPreparationByPair.values())) {
            pending.cancel();
        }
        runtime.chunkPreparationByPair.clear();
        runtime.owned.clear();
        runtime.endpoints.clear();
        runtime.restoredOwners.clear();
        runtime.pendingOpenByOwner.clear();
    }

    public static void finishServerShutdown(MinecraftServer server) {
        STATES.remove(server);
    }

    private static RuntimeState state(MinecraftServer server) {
        return STATES.computeIfAbsent(server, ignored -> new RuntimeState());
    }

    private static boolean isCurrent(MinecraftServer server, RuntimeState runtime) {
        return runtime.active && STATES.get(server) == runtime;
    }

    private static final class RuntimeState {
        private final OwnedPortalPairs owned = new OwnedPortalPairs();
        private final PortalEndpointIndex endpoints = new PortalEndpointIndex();
        private final PortalPairClosures closures = new PortalPairClosures(endpoints, owned,
                (owner, pair) -> cancelPairPreparation(this, owner, pair));
        private final Set<UUID> restoredOwners = new LinkedHashSet<>();
        private final Map<UUID, PendingOpen> pendingOpenByOwner = new HashMap<>();
        private final Map<UUID, PortalChunkPreparation> chunkPreparationByPair = new HashMap<>();
        private boolean active = true;
    }

    private record PendingPair(PortalEntity sourcePortal, PortalHistoryEntry historyEntry) {}
    private record PendingOpen(Requested request, CompletableFuture<?> completion) {}

    public enum OpenResult {
        OPENED,
        PREPARING,
        FAILED
    }

    private PortalPairService() {
    }
}
