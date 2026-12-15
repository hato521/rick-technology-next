package cn.zzydd.mcmod.rick_technology.portal;

import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import cn.zzydd.mcmod.rick_technology.api.RickTechnologyApi;
import cn.zzydd.mcmod.rick_technology.entity.PortalPeekHead;
import net.minecraft.util.Mth;
import cn.zzydd.mcmod.rick_technology.util.EntityPortalData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Mod.EventBusSubscriber(modid = RickPortalTechnology.MOD_ID)
public final class PortalGameEvents {
    /**
     * Portal lifecycle is driven here (once per server tick) instead of the entity
     * tick: on 1.20.1 an endpoint in an extreme chunk that is not fully loaded is
     * never entity-ticked, freezing the portal in OPENING (invisible + wall).
     */
    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            PortalPeek.tick(event.getServer());
            PortalPairService.tickPortals(event.getServer());
            cn.zzydd.mcmod.rick_technology.network.PortalExpiryPacket.afterPortalTick(event.getServer());
        }
    }

    @SubscribeEvent
    public static void onRetarget(cn.zzydd.mcmod.rick_technology.api.PortalTargetCommitted event) {
        // The new confirmed intent supersedes a waiting entrance, including on a bare server.
        PortalPairService.cancelRequest(event.player);
    }

    /**
     * Forge 1.20.1 has no generic entity-tick event. Portal interaction is
     * instead evaluated from the level tick, scanning only the small set of
     * chunks that actually contain portal endpoints (the spatial index), so the
     * per-tick cost stays proportional to the number of loaded portals.
     */
    @SubscribeEvent
    public static void afterLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (!(event.level instanceof ServerLevel serverLevel)) return;
        if (!PortalPairService.hasLoadedPortals(serverLevel)) return;

        Set<Entity> processed = new HashSet<>();
        for (long chunkKey : PortalPairService.loadedPortalChunkKeys(serverLevel)) {
            int[] yBounds = PortalPairService.portalYBounds(serverLevel, chunkKey);
            if (yBounds == null) continue;
            int chunkMinX = ChunkPos.getX(chunkKey) * 16;
            int chunkMinZ = ChunkPos.getZ(chunkKey) * 16;
            // One extra block on every side covers sweeps crossing chunk borders.
            // The vertical range is limited to one section around the doors: a
            // portal face is a fixed-height disc, so an entity must pass within
            // a few blocks of its centre to interact (sweeps are small).
            int minY = Math.max(serverLevel.getMinBuildHeight(), yBounds[0] - 16);
            int maxY = Math.min(serverLevel.getMaxBuildHeight(), yBounds[1] + 16);
            AABB area = new AABB(chunkMinX - 1, minY, chunkMinZ - 1,
                    chunkMinX + 17, maxY, chunkMinZ + 17);
            for (Entity entity : serverLevel.getEntitiesOfClass(Entity.class, area,
                    e -> !(e instanceof PortalEntity || e instanceof PortalPeekHead) && !e.isSpectator() && !e.isRemoved())) {
                if (processed.add(entity)) {
                    tickPortalInteraction(entity, serverLevel, new Vec3(entity.xo, entity.yo, entity.zo), false);
                }
            }
        }
    }

    /** The movement packet handler invokes this only after vanilla has accepted the position.
     * At LevelTick.END the player's interpolation fields may already point at the end of that walk. */
    public static void acceptedMovement(Entity entity, Vec3 previousFeet) {
        if (entity.isRemoved() || entity.isSpectator() || entity.isPassenger()
                || !(entity.level() instanceof ServerLevel level) || previousFeet.equals(entity.position())
                || !PortalPairService.hasLoadedPortals(level)) return;
        tickPortalInteraction(entity, level, previousFeet, true);
    }

    private static void tickPortalInteraction(Entity entity, ServerLevel serverLevel, Vec3 previousFeet, boolean acceptedMove) {
        if (EntityPortalData.hasYellowBorderPass(entity)
                && !RickTechnologyApi.hasYellowBorderPass(entity)) {
            EntityPortalData.removeYellowBorderPass(entity);
        }

        PortalEntity lockedExit = null;
        java.util.UUID lockId = null;
        if (EntityPortalData.hasExitLock(entity)) {
            lockId = EntityPortalData.exitLock(entity);
            // A newly mounted world's section manager may not yet expose the endpoint by UUID.
            // Use the same live endpoint index that already authorized the actual traversal.
            lockedExit=PortalPairService.endpoint(serverLevel.getServer(),serverLevel.dimension().location(),lockId);
            if(lockedExit!=null && lockedExit.level()!=serverLevel)lockedExit=null;
        }

        // Use one bounded segment for both the spatial index and the pixel footprint.
        Vec3 offset = previousFeet.subtract(entity.position());
        offset = new Vec3(Mth.clamp(offset.x, -1024, 1024), Mth.clamp(offset.y, -1024, 1024),
                Mth.clamp(offset.z, -1024, 1024));
        AABB box = entity.getBoundingBox();
        Vec3 previousCenter = box.getCenter().add(offset);
        AABB sweptBounds = box.expandTowards(offset).inflate(0.25);
        List<PortalEntity> nearby = PortalPairService.nearbyPortals(serverLevel, sweptBounds);
        // A neighbouring blocked face or an older ordinary doorway must not win against
        // the owner's live emergency entrance. All admission and exit checks below still apply.
        PortalEntity emergency=null;
        if(entity instanceof ServerPlayer player) {
            for(var portal:nearby) if(portal!=lockedExit && portal.phase()!=PortalEntity.PHASE_CLOSING
                    && portal.transmissionEnabled() && portal.catchesStationaryOwner(entity)) {emergency=portal;break;}
            if (emergency != null && PortalTeleportService.tryTeleport(player, emergency, previousCenter)
                    == PortalTeleportService.TraversalResult.TELEPORTED) {
                emergency.finishFloorStep(player);
                return;
            }
            if (acceptedMove && PortalPeek.movement(player, previousFeet, nearby, lockId)) return;
            if (PortalPeek.isObserving(player)) return;
            if (!acceptedMove && PortalPeek.refreshFloorContact(player, nearby, lockId)) return;
        }
        for (PortalEntity portal : nearby) {
            if (portal == emergency) continue;
            if (lockedExit != null && portal.getUUID().equals(lockedExit.getUUID())) continue;
            // The source already exists while a cold destination is preparing. Remember a
            // deliberate step here, but use the normal admission path only when both ends work.
            boolean floorStep = portal.floorStep(entity, previousFeet, acceptedMove);
            if (portal.phase() == PortalEntity.PHASE_CLOSING && !portal.hasClosingPassage()) continue;
            if (portal.getBoundingBox().inflate(4).intersects(box)) portal.updateBodyWall(entity);
            boolean approaching = portal.crossedPassage(entity, previousCenter);
            if (!portal.blocksMovement(entity)) {
                if (!approaching && !floorStep) continue;
                var result = PortalTeleportService.tryTeleport(entity, portal, previousCenter);
                if (result == PortalTeleportService.TraversalResult.TELEPORTED) {
                    portal.finishFloorStep(entity);
                    return;
                }
            } else if (!approaching && !portal.intersectsPassage(entity)) {
                continue;
            }
            if (approaching) PortalVisuals.contactFromMovement(portal, entity);
            portal.resolveRigidCollision(entity, previousCenter);
            // A blocking correction ends this movement; it is not a new walk into another door.
            break;
        }

        if (lockId != null && (lockedExit == null || !lockedExit.holdsExitLock(entity))) {
            cn.zzydd.mcmod.rick_technology.Diagnostics.debug("PORTAL_EXIT_UNLOCK entity={} level={} feet={} exit={} exitPosition={}",
                    entity.getUUID(),serverLevel.dimension().location(),entity.position(),lockId,
                    lockedExit==null?null:lockedExit.position());
            EntityPortalData.removeExitLock(entity);
        }
    }

    /**
     * Forge 1.20.1 fires LivingHurtEvent inside actuallyHurt, after hurt() has
     * already decided to broadcast damage events and play the hurt sound. Cancelling
     * it removes the damage but leaves the sound. LivingAttackEvent fires first in
     * hurt(), so cancelling there fully suppresses both damage and sound.
     */
    @SubscribeEvent
    public static void onIncomingAttack(LivingAttackEvent event) {
        if (event.getSource().is(DamageTypes.OUTSIDE_BORDER)
                && RickTechnologyApi.hasYellowBorderPass(event.getEntity())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onIncomingDamage(LivingHurtEvent event) {
        if (event.getSource().is(DamageTypes.OUTSIDE_BORDER)
                && RickTechnologyApi.hasYellowBorderPass(event.getEntity())) {
            event.setCanceled(true);
        }
    }

    private PortalGameEvents() {
    }
}
