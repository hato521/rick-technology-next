package cn.zzydd.mcmod.rick_technology.portal;

import cn.zzydd.mcmod.rick_technology.Diagnostics;

import cn.zzydd.mcmod.rick_technology.advancement.ModAdvancements;
import cn.zzydd.mcmod.rick_technology.api.RickTechnologyApi;
import cn.zzydd.mcmod.rick_technology.api.PortalLifecycle;
import cn.zzydd.mcmod.rick_technology.config.ServerConfig;
import cn.zzydd.mcmod.rick_technology.registry.ModSoundEvents;
import net.minecraft.sounds.SoundSource;
import cn.zzydd.mcmod.rick_technology.util.EntityPortalData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.portal.PortalInfo;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class PortalTeleportService {
    /*
     * EntitySectionStorage packs section X/Z into a finite-width long key and
     * expands every collision query by two blocks. A query touching the edge
     * of that range can wrap the sorted-set bounds and crash before it returns
     * any entities. Block collision lookup does not use that entity index.
     */
    private static final double MIN_SAFE_ENTITY_SECTION_QUERY = -33_554_429.0;
    private static final double MAX_SAFE_ENTITY_SECTION_QUERY = 33_554_429.0;
    private static final String CYCLE_PAIR_TAG = "rick_technology:terminal_velocity_pair";
    private static final String CYCLE_START_TAG = "rick_technology:terminal_velocity_start";
    private static final String CYCLE_STEPS_TAG = "rick_technology:terminal_velocity_steps";
    static final double OPENING_DISTANCE = .65;
    private static final double EXIT_CLEARANCE = 0.28;
    private static final double EXIT_SEARCH_STEP = 0.25;

    static void refreshTransmissionState(PortalEntity portal) {
        PortalEntity partner = PortalPairService.partner(portal);
        boolean paired = partner != null && portal.pairId().equals(partner.pairId())
                && PortalPairService.partner(partner) == portal;
        boolean enabled = paired && (!portal.isPersonalPassage() || portal.passage().ready())
                && portal.pairOpeningOrder() != 0 && partner.pairOpeningOrder() != 0
                && !portal.pairSealed() && !partner.pairSealed()
                && portal.acceptsPassagePhase()
                && partner.acceptsPassagePhase()
                && hasAnyExitSpace(portal)
                && hasAnyExitSpace(partner);
        portal.setTransmissionEnabled(enabled);
        if (paired) partner.setTransmissionEnabled(enabled);
    }

    private static boolean hasAnyExitSpace(PortalEntity portal) {
        return hasAnyExitSpace(portal.level(), portal.position(), portal.normal());
    }

    static boolean hasAnyExitSpace(net.minecraft.world.level.BlockGetter view, Vec3 origin, Direction facing) {
        return hasAnyExitSpace(view, origin, facing, 0, new BlockPos.MutableBlockPos());
    }

    // The two 3x3 planes are axis aligned. Floor the plane origin once, then visit
    // cells in the original order. Never inspect an absent chunk on a live level.
    static boolean hasAnyExitSpace(net.minecraft.world.level.BlockGetter view, Vec3 origin, Direction facing,
                                   int rise, BlockPos.MutableBlockPos cursor) {
        for (int side = 1; side >= -1; side -= 2) {
            int x = Mth.floor(origin.x + facing.getStepX() * OPENING_DISTANCE * side);
            int y = Mth.floor(origin.y + rise + facing.getStepY() * OPENING_DISTANCE * side);
            int z = Mth.floor(origin.z + facing.getStepZ() * OPENING_DISTANCE * side);
            if (planeOpen(view, facing, cursor, x, y, z)) return true;
        }
        return false;
    }

    static boolean planeOpen(net.minecraft.world.level.BlockGetter view, Direction facing,
                             BlockPos.MutableBlockPos cursor, int x, int y, int z) {
        boolean floor = facing.getAxis().isVertical();
        int ux = floor ? 1 : facing.getStepZ(), uz = floor ? 0 : -facing.getStepX();
        int vy = floor ? 0 : 1, vz = floor ? -facing.getStepY() : 0;
        for (int du = -1; du <= 1; du++) {
            for (int dv = -1; dv <= 1; dv++) {
                cursor.set(x + ux * du, y + vy * dv, z + uz * du + vz * dv);
                if ((!(view instanceof Level level) || level.hasChunkAt(cursor))
                        && view.getBlockState(cursor).getCollisionShape(view, cursor).isEmpty()) return true;
            }
        }
        return false;
    }

    public static TraversalResult tryTeleport(Entity entity, PortalEntity source) {
        return tryTeleport(entity, source, PortalEntity.previousTickCenter(entity));
    }

    static TraversalResult tryTeleport(Entity entity, PortalEntity source, Vec3 entryCenter) {
        if (source.isPersonalPassage() && !source.passage().accepts(entity, source)) return TraversalResult.BLOCKED;
        PortalEntity target = PortalPairService.partner(source);
        if (!liveTraversal(entity, source, target)) return TraversalResult.BLOCKED;
        var crossing = PortalLifecycle.post(new PortalLifecycle.Traversing(entity, source, target));
        if (crossing.rejected()) {
            source.rejectMovement(entity, true);
            return TraversalResult.BLOCKED;
        }
        try {
            return crossing.run(() -> move(entity, source, target, entryCenter));
        } finally {
            // Keep both faces through Traversed, snapshots, visuals and the enclosing travel scopes.
            // Only confirmed placement consumes the one-way link. A veto must never impersonate arrival.
            if (source.isPersonalPassage()) source.passage().afterTraversal();
        }
    }

    private static boolean liveTraversal(Entity entity, PortalEntity source, PortalEntity target) {
        return !entity.isPassenger() && source.transmissionEnabled() && source.acceptsPassagePhase()
                && target != null && target.transmissionEnabled() && target.acceptsPassagePhase()
                && PortalPairService.partner(target) == source;
    }

    /** Ask the ordinary admission policies and run their scopes only around the loaded exit query.
     * No transit or use notification is emitted while observing. */
    static Vec3 peekExit(ServerPlayer player, PortalEntity source, PortalEntity target, Vec3 entrySide, Vec3 lockedSide) {
        if (source.isPersonalPassage()) return null;
        if (!liveTraversal(player, source, target) || !(target.level() instanceof ServerLevel level)) return null;
        var placement = new PortalPlacementService.Placement(target.position(), target.normal());
        for (var chunk : PortalPlacementRules.requiredChunks(placement)) {
            if (level.getChunkSource().getChunkNow(chunk.x, chunk.z) == null) return null;
        }
        var crossing = PortalLifecycle.post(new PortalLifecycle.Traversing(player, source, target));
        if (crossing.rejected()) return null;
        return crossing.run(() -> {
            if (!liveTraversal(player, source, target)) return null;
            double sign = entrySide.dot(Vec3.atLowerCornerOf(source.normal().getNormal()));
            var exit = locateExit(player, source, target, level, player.getBoundingBox().getCenter(),
                    Basis.entering(source.normal(), sign), sign, lockedSide);
            return exit == null ? null : exit.basis().forward();
        });
    }

    private static Vec3 observedSide(Entity entity, PortalEntity source, PortalEntity target) {
        if (!(entity instanceof ServerPlayer player)) return null;
        PortalPeek.Session peek = PortalPeek.session(player);
        return peek != null && peek.viewReady() && peek.source() == source && peek.target() == target ? peek.exitNormal() : null;
    }

    static Vec3 findPeekHead(ServerPlayer player, PortalEntity target, Vec3 surfacePoint, Vec3 look, Vec3 outward, double stroke) {
        if (!(target.level() instanceof ServerLevel level)) return null;
        double rear = Math.max(.25, PortalPeekSurface.rearExtent(player, look, outward));
        Vec3 first = surfacePoint.add(outward.scale(rear + PortalPeekSurface.CLEARANCE));
        // Validate the continuous zero-to-full sweep before showing the head. An obstruction
        // waits at the original entrance, even if a later position further out would be clear.
        AABB swept = peekHeadBounds(player, look, first).expandTowards(outward.scale(PortalPeekSurface.EXIT_STROKE));
        for (int x = Mth.floor(swept.minX) >> 4; x <= Mth.floor(swept.maxX) >> 4; x++) {
            for (int z = Mth.floor(swept.minZ) >> 4; z <= Mth.floor(swept.maxZ) >> 4; z++) {
                if (level.getChunkSource().getChunkNow(x, z) == null) return null;
            }
        }
        return noBlockCollision(level, player, swept) ? first.add(outward.scale(stroke)) : null;
    }

    private static AABB peekHeadBounds(ServerPlayer player, Vec3 look, Vec3 center) {
        double width = Math.max(.25, PortalPeekSurface.rearExtent(player, look, new Vec3(1, 0, 0)));
        double height = Math.max(.25, PortalPeekSurface.rearExtent(player, look, new Vec3(0, 1, 0)));
        double depth = Math.max(.25, PortalPeekSurface.rearExtent(player, look, new Vec3(0, 0, 1)));
        return new AABB(center.x - width, center.y - height, center.z - depth,
                center.x + width, center.y + height, center.z + depth);
    }

    private static TraversalResult move(Entity entity, PortalEntity source, PortalEntity target, Vec3 entryCenter) {
        // A traversal listener can start another rescue before its scoped move runs.
        if (!source.transmissionEnabled() || !target.transmissionEnabled()) return TraversalResult.BLOCKED;
        if (!(target.level() instanceof ServerLevel targetLevel)) return TraversalResult.BLOCKED;

        Vec3 oldCenter = entity.getBoundingBox().getCenter();
        double sideSign = entrySign(source, entryCenter, oldCenter);
        Basis sourceBasis = Basis.entering(source.normal(), sideSign);
        ExitSolution exit = locateExit(entity, source, target, targetLevel, oldCenter, sourceBasis,
                sideSign, observedSide(entity, source, target));
        if (exit == null) {
            source.rejectMovement(entity, false);
            return TraversalResult.BLOCKED;
        }

        // A walking player's accepted packet displacement includes horizontal input that the
        // server-side deltaMovement does not contain. Other entities integrate their own velocity.
        Vec3 step = oldCenter.subtract(entryCenter);
        Vec3 incoming = entity instanceof ServerPlayer && step.lengthSqr() > 1e-10 ? step : entity.getDeltaMovement();
        Vec3 transformedVelocity = transform(incoming, sourceBasis, exit.basis());
        if (entity instanceof ServerPlayer player && walkingArrival(player, incoming, exit)) {
            WalkingLanding landing = walkingLanding(player, targetLevel, target, exit, transformedVelocity);
            if (landing != null) {
                exit = new ExitSolution(landing.center(), exit.basis());
                transformedVelocity = landing.velocity();
            }
        }
        Vec3 transformedLook = transform(entity.getLookAngle(), sourceBasis, exit.basis()).normalize();
        float yaw = (float)(Mth.atan2(-transformedLook.x, transformedLook.z) * Mth.RAD_TO_DEG);
        float pitch = (float)(Math.asin(Mth.clamp(-transformedLook.y, -1.0, 1.0)) * Mth.RAD_TO_DEG);
        Vec3 destination = centerToPosition(entity, exit.center());

        ServerLevel sourceLevel = (ServerLevel) source.level();

        boolean extremeDestination = Math.abs(destination.x) >= Level.MAX_LEVEL_SIZE
                || Math.abs(destination.z) >= Level.MAX_LEVEL_SIZE;
        if (extremeDestination) {
            Diagnostics.info(
                    "[BTC_COORD] Yellow traversal requested: entity={} source={} target={} destination=({}, {}, {})",
                    entity.getUUID(), source.position(), target.position(),
                    destination.x, destination.y, destination.z);
        }

        boolean grantsYellowPass = target.style() == PortalStyle.YELLOW
                && ServerConfig.evilMortyBypassesWorldBorder();
        ResourceLocation previousPass = EntityPortalData.hasYellowBorderPass(entity)
                ? EntityPortalData.yellowBorderPassDimension(entity)
                : null;
        // Install destination authorization before applying the transition so
        // no same-tick movement/collision path can observe an unauthorized
        // yellow arrival and push it back once.
        if (grantsYellowPass) {
            EntityPortalData.setYellowBorderPassDimension(entity, targetLevel.dimension().location());
        }

        Entity moved;
        if (entity instanceof ServerPlayer player) PortalPeek.end(player);
        if (sourceLevel == targetLevel) {
            // Forge changeDimension sends a respawn and removes the player even when both worlds
            // are identical. An in-world correction keeps the camera, input and tracking intact.
            if (entity instanceof ServerPlayer player) {
                player.connection.teleport(destination.x, destination.y, destination.z, yaw, pitch);
                // 同维穿门后，确认包只更新 lastGood。下一连接刻前已经可能收到出口的第一步。
                // 以服务端实际落点更新两个基准，保留原版确认序号、速度检查和后续运动。
                player.connection.resetPosition();
            } else {
                entity.moveTo(destination.x, destination.y, destination.z, yaw, pitch);
            }
            moved = entity;
        } else if (source.isPersonalPassage()) {
            var passage = source.passage();
            if (!passage.begin(entity, source)) return TraversalResult.BLOCKED;
            try {
                moved = changeWorld(entity, targetLevel, target, destination, transformedVelocity, yaw, pitch, false);
                if (moved != entity || moved.level() != targetLevel || !passage.used()) return TraversalResult.BLOCKED;
            } finally {
                passage.finish();
            }
        } else {
            moved = changeWorld(entity, targetLevel, target, destination, transformedVelocity, yaw, pitch, grantsYellowPass);
        }
        if (moved == null) {
            if (previousPass == null) EntityPortalData.removeYellowBorderPass(entity);
            else EntityPortalData.setYellowBorderPassDimension(entity, previousPass);
            return TraversalResult.BLOCKED;
        }
        moved.setDeltaMovement(transformedVelocity);
        moved.setYHeadRot(yaw);
        moved.fallDistance = 0;
        moved.setPortalCooldown(20);
        EntityPortalData.setExitLock(moved, target.getUUID());
        if (moved instanceof ServerPlayer player) player.connection.send(new ClientboundSetEntityMotionPacket(player));
        // Sync the previous-tick position: the
        // 1.20.1 portal-interaction scan builds its swept AABB from xo/yo/zo,
        // and a stale pre-teleport value would make the next scan span from the
        // old to the extreme new position, exploding the chunk index.
        moved.xo = moved.getX();
        moved.yo = moved.getY();
        moved.zo = moved.getZ();
        if (extremeDestination) {
            Diagnostics.info(
                    "[BTC_COORD] Yellow traversal applied: entity={} actual=({}, {}, {}) dimension={} extremeAuthorized={}",
                    moved.getUUID(), moved.getX(), moved.getY(), moved.getZ(),
                    moved.level().dimension().location(), RickTechnologyApi.mayUseExtremeCoordinates(moved));
        }
        if (grantsYellowPass && !targetLevel.getWorldBorder().isWithinBounds(moved.getBoundingBox())) {
            EntityPortalData.setYellowBorderPassDimension(moved, targetLevel.dimension().location());
            if (extremeDestination) {
                Diagnostics.info(
                        "[BTC_COORD] Yellow border pass granted: entity={} actual=({}, {}, {}) dimension={}",
                        moved.getUUID(), moved.getX(), moved.getY(), moved.getZ(),
                        targetLevel.dimension().location());
            }
            if (moved instanceof ServerPlayer player) {
                ModAdvancements.grant(player, ModAdvancements.BREAK_FINITE_CURVE);
            }
        } else if (grantsYellowPass) {
            EntityPortalData.removeYellowBorderPass(moved);
        }
        if (moved instanceof ServerPlayer player) {
            recordTerminalVelocityStep(player, source, target, player.server.overworld().getGameTime());
        }
        Vec3 touch = planeContact(source, entryCenter, oldCenter);
        return traversed(moved, source, target, touch, sourceBasis.forward(), exit);
    }

    private static Entity changeWorld(Entity entity, ServerLevel targetLevel, PortalEntity target,
                                      Vec3 destination, Vec3 transformedVelocity, float yaw, float pitch, boolean grantsYellowPass) {
        net.minecraftforge.common.util.ITeleporter teleporter = new net.minecraftforge.common.util.ITeleporter() {
            @Override
            public PortalInfo getPortalInfo(Entity teleported, ServerLevel destLevel,
                                            java.util.function.Function<ServerLevel, PortalInfo> defaultPortalInfo) {
                return new PortalInfo(destination, transformedVelocity, yaw, pitch);
            }

            @Override
            public boolean playTeleportSound(ServerPlayer teleported, ServerLevel sourceLevel,
                                             ServerLevel destLevel) {
                // Keep the vanilla teleport sound out of portal travel; only the
                // portal travel audio is delivered with the committed traversal.
                return false;
            }

            @Override
            public Entity placeEntity(Entity teleported, ServerLevel currentLevel, ServerLevel destLevel,
                                      float teleportYaw,
                                      java.util.function.Function<Boolean, Entity> defaultEntity) {
                Entity placed = defaultEntity.apply(false);
                // A level's join event may be cancelled even after vanilla has changed
                // the dimension key. Confirm membership before any inventory settlement.
                if (target.isPersonalPassage()) target.passage().arrived(placed);
                placed.setDeltaMovement(transformedVelocity);
                placed.setYRot(yaw);
                placed.setXRot(pitch);
                if (grantsYellowPass && !destLevel.getWorldBorder().isWithinBounds(placed.getBoundingBox())) {
                    EntityPortalData.setYellowBorderPassDimension(placed, destLevel.dimension().location());
                }
                return placed;
            }
        };
        if (target.isPersonalPassage()) target.passage().bind(teleporter);
        return target.style() == PortalStyle.YELLOW
                ? RickTechnologyApi.withExtremeCoordinateTransition(entity,
                () -> entity.changeDimension(targetLevel, teleporter))
                : entity.changeDimension(targetLevel, teleporter);
    }

    private static TraversalResult traversed(Entity moved, PortalEntity source, PortalEntity target,
                                             Vec3 touch, Vec3 incoming, ExitSolution exit) {
        var riders=moved.getSelfAndPassengers().filter(ServerPlayer.class::isInstance).map(ServerPlayer.class::cast).toList();
        if(riders.size()<=1){
            // Observers hear the original spatial event at both faces. The traveller hears its
            // own relative sound on the first visible frame, once the destination is drawable.
            ServerPlayer except=riders.isEmpty()?null:riders.get(0);
            for(var face:List.of(source,target)) face.level().playSound(except,face.getX(),face.getY(),face.getZ(),
                    ModSoundEvents.PORTAL_TRAVEL.get(),SoundSource.PLAYERS,1f,1f);
        }else{
            for(var face:List.of(source,target)) {
                var level=(ServerLevel)face.level();
                for(var viewer:level.getPlayers(p->!riders.contains(p)&&p.distanceToSqr(face)<256))
                    viewer.connection.send(new net.minecraft.network.protocol.game.ClientboundSoundPacket(
                            ModSoundEvents.PORTAL_TRAVEL.getHolder().orElseThrow(),SoundSource.PLAYERS,
                            face.getX(),face.getY(),face.getZ(),1f,1f,level.random.nextLong()));
            }
        }
        PortalLifecycle.post(new PortalLifecycle.Traversed(moved, source, target));
        cn.zzydd.mcmod.rick_technology.snapshot.SnapshotServer.arrived(riders,source,target,exit.center(),exit.basis().forward());
        PortalVisuals.traversed(source, target, moved, touch, incoming, exit.center(), exit.basis().forward());
        return TraversalResult.TELEPORTED;
    }

    private static void recordTerminalVelocityStep(ServerPlayer player, PortalEntity source,
                                                   PortalEntity target, long gameTime) {
        // The Portal-inspired challenge requires a pair of floor/ceiling portals.
        // A horizontal portal has a vertical normal (UP or DOWN).
        if (source.normal().getAxis() != Direction.Axis.Y
                || target.normal().getAxis() != Direction.Axis.Y) {
            return;
        }
        var data = player.getPersistentData();
        boolean samePair = data.hasUUID(CYCLE_PAIR_TAG) && data.getUUID(CYCLE_PAIR_TAG).equals(source.pairId());
        boolean withinWindow = samePair && gameTime - data.getLong(CYCLE_START_TAG) <= 600L;

        int steps;
        if (!withinWindow) {
            data.putUUID(CYCLE_PAIR_TAG, source.pairId());
            data.putLong(CYCLE_START_TAG, gameTime);
            steps = 1;
        } else {
            // This method is reached only after a server-authoritative successful traversal.
            // Counting those traversals directly avoids endpoint UUID/exit-lock timing from
            // suppressing otherwise valid A->B->A cycles.
            steps = data.getInt(CYCLE_STEPS_TAG) + 1;
        }
        data.putInt(CYCLE_STEPS_TAG, steps);

        if (steps >= 10) {
            ModAdvancements.grant(player, ModAdvancements.TERMINAL_VELOCITY);
            data.remove(CYCLE_PAIR_TAG);
            data.remove(CYCLE_START_TAG);
            data.remove(CYCLE_STEPS_TAG);
        }
    }

    public enum TraversalResult {
        TELEPORTED,
        BLOCKED
    }

    /** Read-only. Predict with the same body, offsets, both sides and collision checks as the real transition.
     * Floating exits are valid: no floor/support condition is part of this test. */
    static boolean fitsAtExit(Entity entity, PortalEntity source) {
        if (source.isPersonalPassage() && !source.passage().accepts(entity, source)) return false;
        PortalEntity target = PortalPairService.partner(source);
        if (target == null || !(target.level() instanceof ServerLevel level) || !target.transmissionEnabled()) return false;
        Vec3 center = entity.getBoundingBox().getCenter();
        double sign = entrySign(source, center, center);
        return locateExit(entity, source, target, level, center, Basis.entering(source.normal(), sign), sign, null) != null;
    }

    private static double entrySign(PortalEntity source, Vec3 previous, Vec3 current) {
        double side = source.signedPlaneDistance(previous);
        if (Math.abs(side) < 1e-4) side = source.signedPlaneDistance(current);
        return side >= 0 ? 1 : -1;
    }

    private static Vec3 planeContact(PortalEntity source, Vec3 previous, Vec3 current) {
        double before = source.signedPlaneDistance(previous), after = source.signedPlaneDistance(current);
        // Fast travellers can move tangentially as well. Pick the plane intersection when their
        // centres straddle it, otherwise use the tangent of the centre at the accepted contact.
        return before * after < 0 ? previous.lerp(current, before / (before - after)) : current;
    }

    private static ExitSolution locateExit(Entity entity, PortalEntity source, PortalEntity target, ServerLevel targetLevel,
                                           Vec3 oldCenter, Basis sourceBasis, double sideSign, Vec3 lockedSide) {
        Basis preferredTargetBasis = Basis.exiting(target.normal(), sideSign);
        Vec3 relative = oldCenter.subtract(source.position());
        double localU = relative.dot(sourceBasis.u());
        double localV = relative.dot(sourceBasis.v());

        boolean walking = entity.onGround() && !entity.isNoGravity()
                && (!source.normal().getAxis().isVertical() || source.standsOnFloor(entity) || source.catchesStationaryOwner(entity))
                && !target.normal().getAxis().isVertical()
                && !(entity instanceof ServerPlayer p && p.getAbilities().flying);
        return findSafeExit(entity, targetLevel, target, preferredTargetBasis, localU, localV, walking, lockedSide);
    }

    private static ExitSolution findSafeExit(Entity entity, ServerLevel level, PortalEntity target,
                                             Basis preferredBasis, double preferredU, double preferredV, boolean walking, Vec3 lockedSide) {
        double maxOffset = maxExitOffset(entity.getBbWidth());
        double clampedU = Mth.clamp(preferredU, -maxOffset, maxOffset);
        double clampedV = Mth.clamp(preferredV, -maxOffset, maxOffset);
        Vec3 preferredTangent = preferredBasis.u().scale(clampedU)
                .add(preferredBasis.v().scale(clampedV));

        // Once a player sees an exit, rechecking a fresh movement or key press must use
        // that very side. Keep the original world-space tangent if the rear was chosen.
        if (lockedSide != null) {
            Basis fixed = Basis.create(lockedSide);
            return findSafeExitOnSide(entity, level, target, fixed, preferredTangent.dot(fixed.u()),
                    preferredTangent.dot(fixed.v()), maxOffset, walking);
        }

        ExitSolution preferredSide = findSafeExitOnSide(
                entity, level, target, preferredBasis,
                preferredTangent.dot(preferredBasis.u()), preferredTangent.dot(preferredBasis.v()), maxOffset, walking);
        if (preferredSide != null) return preferredSide;

        Basis oppositeBasis = Basis.create(preferredBasis.forward().scale(-1.0));
        return findSafeExitOnSide(
                entity, level, target, oppositeBasis,
                preferredTangent.dot(oppositeBasis.u()), preferredTangent.dot(oppositeBasis.v()), maxOffset, walking);
    }

    private static ExitSolution findSafeExitOnSide(Entity entity, ServerLevel level, PortalEntity target,
                                                    Basis basis, double preferredU, double preferredV,
                                                    double maxOffset, boolean walking) {
        double forwardExtent = projectedHalfExtent(entity.getBoundingBox(), target.normal().getAxis());

        if (walking) {
            // Reconcile the eye-height source and the block-centred terminal against the actual
            // top surface. Slabs and stairs retain their shape; a floating exit has no support.
            Vec3 center = target.position().add(basis.u().scale(preferredU)).add(basis.v().scale(preferredV))
                    .add(basis.forward().scale(forwardExtent + EXIT_CLEARANCE));
            double step = entity.maxUpStep();
            AABB raised = entity.getBoundingBox().move(center.subtract(entity.getBoundingBox().getCenter())).move(0, step, 0);
            double down = walkingDrop(raised, step, level.getBlockCollisions(entity,
                    raised.expandTowards(0, -2 * step, 0)));
            if (Double.isFinite(down)) {
                ExitSolution ground = checkExit(entity, level, target, basis, preferredU, preferredV + step + down, forwardExtent);
                if (ground != null) return ground;
            }
        }
        ExitSolution preferred = checkExit(entity, level, target, basis, preferredU, preferredV, forwardExtent);
        if (preferred != null) return preferred;
        for (LocalExit offset : exitCandidates(preferredU, preferredV, maxOffset)) {
            if (offset.u() == preferredU && offset.v() == preferredV) continue;
            ExitSolution candidate = checkExit(entity, level, target, basis, offset.u(), offset.v(), forwardExtent);
            if (candidate != null) return candidate;
        }
        return null;
    }

    // The initial walking fit can land between quarter-block offsets, e.g. on a 3/16 trapdoor.
    static double walkingDrop(AABB raised, double step, Iterable<VoxelShape> collisions) {
        double down = Shapes.collide(Direction.Axis.Y, raised, collisions, -2 * step);
        return down > -2 * step + 1e-7 ? down : Double.NaN;
    }

    private static double maxExitOffset(double width) {
        return Math.max(0.0, PortalEntity.PASSAGE_RADIUS - width * 0.5 - 0.1);
    }

    private static Vec3 exitCenter(Vec3 origin, Basis basis, double u, double v, double extent) {
        return origin.add(basis.u().scale(u)).add(basis.v().scale(v))
                .add(basis.forward().scale(extent + EXIT_CLEARANCE));
    }

    // Before contact there is no entry tangent. Reuse the real fallback grid on both sides.
    static List<AABB> standingOffsets(Direction normal) {
        double width = 0.6F, height = 1.8F;
        var grid = exitCandidates(0, 0, maxExitOffset(width));
        var boxes = new ArrayList<AABB>(grid.size() * 2);
        for (int sign : new int[]{1, -1}) {
            var basis = Basis.exiting(normal, sign);
            double extent = (normal.getAxis().isVertical() ? height : width) / 2;
            for (var offset : grid) {
                Vec3 center = exitCenter(Vec3.ZERO, basis, offset.u(), offset.v(), extent);
                boxes.add(AABB.ofSize(center, width, height, width));
            }
        }
        return List.copyOf(boxes);
    }

    private static ExitSolution checkExit(Entity entity, ServerLevel level, PortalEntity target, Basis basis,
                                          double u, double v, double forwardExtent) {
        Vec3 center = exitCenter(target.position(), basis, u, v, forwardExtent);
        Vec3 destination = centerToPosition(entity, center);
        AABB candidate = entity.getBoundingBox().move(destination.subtract(entity.position()));
        BlockPos candidateCenter = BlockPos.containing(candidate.getCenter());
        boolean bypassesEngineLimits = target.style() == PortalStyle.YELLOW
                && RickTechnologyApi.extremeCoordinatesEnabled();
        boolean withinEngineLimits = (bypassesEngineLimits || Level.isInSpawnableBounds(candidateCenter))
                && candidate.minY >= level.getMinBuildHeight() - 64;
        boolean withinConfiguredBorder = (target.style() == PortalStyle.YELLOW
                && ServerConfig.evilMortyBypassesWorldBorder())
                || level.getWorldBorder().isWithinBounds(candidate);
        boolean collisionFree = bypassesEngineLimits && !supportsEntityCollisionQuery(candidate)
                ? noBlockCollision(level, entity, candidate)
                : level.noCollision(entity, candidate);
        return withinEngineLimits && withinConfiguredBorder && collisionFree ? new ExitSolution(center, basis) : null;
    }

    private static boolean supportsEntityCollisionQuery(AABB box) {
        return box.minX >= MIN_SAFE_ENTITY_SECTION_QUERY
                && box.maxX <= MAX_SAFE_ENTITY_SECTION_QUERY
                && box.minZ >= MIN_SAFE_ENTITY_SECTION_QUERY
                && box.maxZ <= MAX_SAFE_ENTITY_SECTION_QUERY;
    }

    /**
     * 1.20.1 has no {@code Level.noBlockCollision}; the block-only shape list
     * returned by {@code CollisionGetter.getBlockCollisions} is an Iterable, so
     * scan it manually. Used only when the entity-section index would be unsafe
     * to query at extreme coordinates.
     */
    private static boolean noBlockCollision(ServerLevel level, Entity entity, AABB box) {
        for (VoxelShape shape : level.getBlockCollisions(entity, box)) {
            if (!shape.isEmpty()) return false;
        }
        return true;
    }

    // The grid is independent of the world. Only an exact player-width match can share it.
    // A shifted traveller still sorts by its actual tangent. Equal distances keep U/V order.
    private static final double PLAYER_MAX_OFFSET = maxExitOffset(.6F);
    private static final LocalExit[] PLAYER_GRID = exitGrid(PLAYER_MAX_OFFSET);
    private static final List<LocalExit> CENTERED_PLAYER_GRID =
            List.copyOf(orderByDistance(PLAYER_GRID.clone(), 0, 0));

    private static List<LocalExit> exitCandidates(double preferredU, double preferredV, double maxOffset) {
        if (maxOffset == PLAYER_MAX_OFFSET && preferredU == 0 && preferredV == 0) return CENTERED_PLAYER_GRID;
        var points = maxOffset == PLAYER_MAX_OFFSET ? PLAYER_GRID.clone() : exitGrid(maxOffset);
        return orderByDistance(points, preferredU, preferredV);
    }

    private static List<LocalExit> orderByDistance(LocalExit[] points, double preferredU, double preferredV) {
        // The 0.25-block grid has just 81 offsets for a player. Insert after ties.
        // Keep scratch data local to this search, including reentrant collision queries.
        double[] distances = new double[points.length];
        for (int i = 0; i < points.length; i++) {
            LocalExit point = points[i];
            double d = point.distanceSquared(preferredU, preferredV);
            int j = i;
            while (j > 0 && d < distances[j - 1]) {
                distances[j] = distances[j - 1];
                points[j] = points[j - 1];
                j--;
            }
            points[j] = point;
            distances[j] = d;
        }
        return Arrays.asList(points);
    }

    private static LocalExit[] exitGrid(double maxOffset) {
        int steps = (int)Math.ceil(maxOffset / EXIT_SEARCH_STEP);
        int width = 2 * steps + 1, count = 0;
        LocalExit[] candidates = new LocalExit[width * width];
        for (int uStep = -steps; uStep <= steps; uStep++) {
            double u = Mth.clamp(uStep * EXIT_SEARCH_STEP, -maxOffset, maxOffset);
            for (int vStep = -steps; vStep <= steps; vStep++) {
                double v = Mth.clamp(vStep * EXIT_SEARCH_STEP, -maxOffset, maxOffset);
                if (u * u + v * v > maxOffset * maxOffset + 1.0E-6) continue;
                candidates[count++] = new LocalExit(u, v);
            }
        }
        return Arrays.copyOf(candidates, count);
    }

    private static Vec3 centerToPosition(Entity entity, Vec3 center) {
        AABB box = entity.getBoundingBox();
        return new Vec3(center.x, center.y - box.getYsize() * 0.5, center.z);
    }

    private static boolean walkingArrival(ServerPlayer player, Vec3 incoming, ExitSolution exit) {
        // The accepted packet is also the source of momentum. Never treat a launch, a fall,
        // a mounted crossing or the underside of a ceiling as a step onto a platform.
        return player.onGround() && !player.isSprinting() && !player.getAbilities().flying
                && !player.isFallFlying() && !player.isSwimming() && !player.isInWater()
                && !player.isInLava() && !player.isNoGravity() && !player.isPassenger() && !player.isVehicle()
                && player.fallDistance < .25F && Math.abs(incoming.y) <= .14
                && incoming.horizontalDistanceSqr() <= .30 * .30 && exit.basis().forward().y >= 0;
    }

    private record WalkingLanding(Vec3 center, Vec3 velocity) {}

    private static WalkingLanding walkingLanding(ServerPlayer player, ServerLevel level, PortalEntity portal,
                                                 ExitSolution exit, Vec3 velocity) {
        Vec3 feet = centerToPosition(player, exit.center());
        // All sample sites and the drift projection fit inside this local window. Collect block
        // shapes once per actual slow crossing. Door readiness, peek and per-tick scans never enter here.
        double step = Math.min(.65, player.maxUpStep());
        if (step <= 0) return null;
        AABB window = new AABB(feet.x - 1.75, feet.y - step - .1, feet.z - 1.75,
                feet.x + 1.75, feet.y + step + .1, feet.z + 1.75);
        // A shape can protrude from an adjacent block. Discard this optional adjustment at
        // unloaded boundaries, even if a modded collision getter would request the neighbour.
        if (!level.hasChunksAt(BlockPos.containing(window.minX - 1, window.minY, window.minZ - 1),
                BlockPos.containing(window.maxX + 1, window.maxY, window.maxZ + 1))) return null;
        List<VoxelShape> floor = new ArrayList<>();
        level.getBlockCollisions(player, window).forEach(floor::add);
        if (floor.isEmpty()) return null;

        // The far end of a narrow ledge can be outside the old forward offset. Try the
        // original foot column first, then move toward the face centre on the same exit side.
        Vec3 outward = exit.basis().forward();
        Vec3 toward = new Vec3(portal.getX() + outward.x * .035 - feet.x, 0,
                portal.getZ() + outward.z * .035 - feet.z);
        if (toward.lengthSqr() > .75 * .75) toward = toward.normalize().scale(.75);
        for (int i = 0; i < 3; i++) {
            Vec3 site = feet.add(toward.scale(i * .5));
            double y = supportTop(site, step, floor);
            if (!Double.isFinite(y)) continue;
            Vec3 standing = new Vec3(site.x, y, site.z);
            AABB body = player.getBoundingBox().move(standing.subtract(player.position()));
            if (body.minY < level.getMinBuildHeight() - 64
                    || body.getCenter().subtract(portal.position()).dot(outward) <= 0) continue;
            // Check clearance along the short horizontal correction above both top surfaces;
            // an intervening wall cannot be skipped. Never extend the block-only extreme query
            // exception to an entity query outside Minecraft's safe section index.
            AABB path = body.move(0, Math.max(0, feet.y - y), 0)
                    .expandTowards(feet.x - site.x, 0, feet.z - site.z);
            if (!supportsEntityCollisionQuery(path) || !level.getWorldBorder().isWithinBounds(body)
                    || !level.noCollision(player, path) || (!body.equals(path) && !level.noCollision(player, body))) continue;
            Vec3 carried = supportedDrift(standing, velocity, outward.y > 0, floor);
            if (Diagnostics.isDetailed()) Diagnostics.debug("PORTAL_WALK_LANDING pair={} sample={} feet={} velocity={} carried={}",
                    portal.pairId(), i, standing, velocity, carried);
            return new WalkingLanding(body.getCenter(), carried);
        }
        return null;
    }

    private static double supportTop(Vec3 feet, double reach, List<VoxelShape> floor) {
        // A narrow column under the player's centre rejects a mere toe over the edge.
        double start = feet.y + reach + .001;
        AABB sole = new AABB(feet.x - .025, start, feet.z - .025,
                feet.x + .025, start + .01, feet.z + .025);
        double range = 2 * reach + .002;
        double down = Shapes.collide(Direction.Axis.Y, sole, floor, -range);
        return down > -range + 1e-7 ? start + down : Double.NaN;
    }

    private static Vec3 supportedDrift(Vec3 feet, Vec3 velocity, boolean floorExit, List<VoxelShape> floor) {
        // Ground friction normally carries a released step for several ticks. Brake only
        // an inherited component leading off this ledge; the next real input remains vanilla.
        double dx = velocity.x * 3, dz = velocity.z * 3;
        double y = floorExit ? Math.min(0, velocity.y) : velocity.y;
        if (Double.isFinite(supportTop(feet.add(dx, 0, dz), .08, floor))) return new Vec3(velocity.x, y, velocity.z);
        boolean xSafe = Double.isFinite(supportTop(feet.add(dx, 0, 0), .08, floor));
        boolean zSafe = Double.isFinite(supportTop(feet.add(0, 0, dz), .08, floor));
        // At a corner both axis paths can be safe, while their diagonal is not.
        if (xSafe && zSafe) {
            if (Math.abs(dx) >= Math.abs(dz)) zSafe = false; else xSafe = false;
        }
        return new Vec3(xSafe ? velocity.x : 0, y, zSafe ? velocity.z : 0);
    }

    private static double projectedHalfExtent(AABB box, Direction.Axis axis) {
        return switch (axis) {
            case X -> box.getXsize() * 0.5;
            case Y -> box.getYsize() * 0.5;
            case Z -> box.getZsize() * 0.5;
        };
    }

    private static Vec3 transform(Vec3 vector, Basis source, Basis target) {
        return target.u().scale(vector.dot(source.u()))
                .add(target.v().scale(vector.dot(source.v())))
                .add(target.forward().scale(vector.dot(source.forward())));
    }

    private record Basis(Vec3 u, Vec3 v, Vec3 forward) {
        private static Basis entering(Direction normal, double sideSign) {
            return create(Vec3.atLowerCornerOf(normal.getNormal()).scale(-sideSign));
        }

        private static Basis exiting(Direction normal, double sideSign) {
            return create(Vec3.atLowerCornerOf(normal.getNormal()).scale(sideSign));
        }

        private static Basis create(Vec3 forward) {
            Vec3 u = Math.abs(forward.y) > 0.5 ? new Vec3(1.0, 0.0, 0.0)
                    : new Vec3(forward.z, 0.0, -forward.x).normalize();
            Vec3 v = forward.cross(u).normalize();
            return new Basis(u, v, forward);
        }
    }

    private record ExitSolution(Vec3 center, Basis basis) {
    }

    private record LocalExit(double u, double v) {
        double distanceSquared(double preferredU, double preferredV) {
            return Mth.square(u - preferredU) + Mth.square(v - preferredV);
        }
    }

    private PortalTeleportService() {
    }
}
