package cn.zzydd.mcmod.rick_technology.portal;

import cn.zzydd.mcmod.rick_technology.advancement.ModAdvancements;
import cn.zzydd.mcmod.rick_technology.api.PortalLifecycle.Closing;
import cn.zzydd.mcmod.rick_technology.api.PortalSeverancePolicy;
import cn.zzydd.mcmod.rick_technology.config.PortalClosingDamageMode;
import cn.zzydd.mcmod.rick_technology.config.ServerConfig;
import cn.zzydd.mcmod.rick_technology.entity.PortalPeekHead;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;

import javax.annotation.Nullable;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** One terminal close, shared by the two ends. Never retained by the entity or the world. */
final class PortalSeverance {
    private final Closing close;
    @Nullable private final PortalSeverancePolicy policy;
    private final Set<UUID> attempted = new HashSet<>();

    PortalSeverance(Closing close) {
        this.close = close;
        this.policy = close.severancePolicy();
    }

    void apply(List<PortalPeek.Session> peeks) {
        for (PortalEntity portal : close.endpoints) {
            if (!(portal.level() instanceof ServerLevel level) || portal.isRemoved()) continue;
            var configured = ServerConfig.portalClosingDamageMode();
            if (close.protectsFromSeverance(portal, configured)) continue;
            var mode = policy == null ? configured : policy.mode(portal, configured);
            if (mode == PortalClosingDamageMode.OFF) continue;

            // A virtual head is never a second geometry candidate. Check the live session
            // again because a previous hit can end or replace it synchronously.
            for (var peek : peeks) {
                var player = peek.player();
                if (!peek.viewReady() || peek.source() != portal || !player.isAlive()) continue;
                var current = PortalPeek.session(player);
                if (current != null && current.id().equals(peek.id()))
                    attempt(level, portal, mode, player, true);
            }

            float scale = policy != null && policy.useFullFace() ? 1F : portal.lastClosingFace();
            if (scale <= 0) continue;
            var center = portal.lastClosingCenter();
            var bounds = portal.apertureBounds(center, scale).inflate(.08);
            for (LivingEntity living : level.getEntitiesOfClass(LivingEntity.class, bounds)) {
                if (living instanceof PortalPeekHead || !living.isAlive()) continue;
                if (PortalFootprint.intersects(portal.normal(), center, scale, living.getBoundingBox(), .12))
                    attempt(level, portal, mode, living, false);
            }
        }
    }

    private void attempt(ServerLevel level, PortalEntity portal, PortalClosingDamageMode mode,
                         LivingEntity target, boolean peeking) {
        if (!mode.canSever(target) || policy != null && !policy.canHit(portal, target)) return;
        if (!attempted.add(target.getUUID())) return;

        var type = level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE)
                .getHolderOrThrow(ModDamageTypes.PORTAL_SEVERANCE);
        var source = new PortalSeveranceDamageSource(type, close.closer);
        ServerPlayer watcher = peeking && target instanceof ServerPlayer player ? player : null;
        // A cancelled Forge death can leave health at zero. Require the actual death record
        // and this exact damage source, even on a repeat death at the same coordinates.
        var previousDeath = watcher == null ? null : watcher.getLastDeathLocation();
        boolean hit = policy == null ? target.hurt(source, Float.MAX_VALUE) : policy.hurt(portal, target, source);
        if (hit && watcher != null && watcher.getLastDeathLocation() != previousDeath
                && watcher.getLastDamageSource() == source) {
            ModAdvancements.grant(watcher, ModAdvancements.SEASON_9_EPISODE_6);
        }
    }
}
