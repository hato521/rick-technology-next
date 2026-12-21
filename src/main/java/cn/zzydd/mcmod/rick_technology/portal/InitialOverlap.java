package cn.zzydd.mcmod.rick_technology.portal;

import cn.zzydd.mcmod.rick_technology.Diagnostics;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

import java.util.UUID;

/** A destination can materialize around a selected entity. Each endpoint protects its own exit. */
final class InitialOverlap {
    private InitialOverlap() {}

    static boolean skipContact(PortalEntity portal, Entity mover) {
        UUID selected = portal.initialOverlap;
        if (selected == null || !selected.equals(mover.getUUID())) return false;
        // The step that crosses the outer boundary is still outward. Only later motion can enter.
        if (!portal.holdsExitLock(mover)) release(portal, selected);
        return portal.transmissionEnabled() && !portal.blocksMovement(mover);
    }

    static void afterMovement(PortalEntity portal, UUID selected) {
        // A teleport can bypass the nearby sweep. Absence in the loaded index by itself does
        // not prove death or departure: players may reconnect after their door has loaded.
        var level = (ServerLevel) portal.level();
        var target = level.getEntity(selected);
        if (target != null && (!target.isAlive() || !portal.holdsExitLock(target)))
            release(portal, selected);
    }

    private static void release(PortalEntity portal, UUID selected) {
        portal.initialOverlap = null;
        Diagnostics.debug("PORTAL_INITIAL_OVERLAP_RELEASED pair={} entity={}", portal.pairId(), selected);
    }
}
