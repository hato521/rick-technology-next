package cn.zzydd.mcmod.rick_technology.portal;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Only nearby controlled movers need server-side prediction. Ownership is the loaded endpoint;
 * a new endpoint (or a server restart) never inherits a transient rejection. */
final class PortalBodyWalls {
    private static final class Contact {
        long seen, nextCheck;
        double width, height;
        boolean policy;
    }
    private final Map<UUID, Contact> nearby = new HashMap<>();

    // Preserve the four-block margin on the portal bounds. Avoid a temporary AABB per nearby
    // endpoint on JVMs that do not inline the whole movement and initial-overlap path.
    private static boolean nearBodyWall(AABB portal, AABB mover) {
        return mover.intersects(portal.minX - 4, portal.minY - 4, portal.minZ - 4,
                portal.maxX + 4, portal.maxY + 4, portal.maxZ + 4);
    }

    void inspect(PortalEntity portal, Entity mover) {
        if (!controlled(mover) || !portal.transmissionEnabled()) return;
        AABB box = mover.getBoundingBox();
        if (!nearBodyWall(portal.getBoundingBox(), box)) return;
        long now = portal.level().getGameTime();
        Contact c = nearby.computeIfAbsent(mover.getUUID(), ignored -> new Contact());
        c.seen = now;
        if (c.policy) {
            // A rejected third-party Traversing event is a real attempt. Do not replay it while
            // the player is pushing against the wall. A deliberate step back allows a fresh attempt.
            double extent = portal.normal().getAxis().choose(box.getXsize(), box.getYsize(), box.getZsize()) * .5;
            if (Math.abs(portal.signedPlaneDistance(box.getCenter())) <= extent + .65) return;
            c.policy = false;
            c.nextCheck = now;
        }
        if (now < c.nextCheck && c.width == box.getXsize() && c.height == box.getYsize()) return;
        c.width = box.getXsize();
        c.height = box.getYsize();
        c.nextCheck = now + 5;
        portal.publishBodyWall(mover.getUUID(), !PortalTeleportService.fitsAtExit(mover, portal));
    }

    void deny(PortalEntity portal, Entity mover, boolean policy) {
        if (!controlled(mover)) return;
        Contact c = nearby.computeIfAbsent(mover.getUUID(), ignored -> new Contact());
        c.seen = portal.level().getGameTime();
        c.nextCheck = c.seen + 5;
        c.policy = policy;
        portal.publishBodyWall(mover.getUUID(), true);
    }

    void prune(PortalEntity portal, long now) {
        if (nearby.isEmpty()) return;
        var it = nearby.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            if (now - entry.getValue().seen > 10) {
                portal.publishBodyWall(entry.getKey(), false);
                it.remove();
            }
        }
    }

    private static boolean controlled(Entity mover) {
        return mover instanceof ServerPlayer || mover.getControllingPassenger() instanceof ServerPlayer;
    }
}
