package cn.zzydd.mcmod.rick_technology.api;

import cn.zzydd.mcmod.rick_technology.portal.PortalEntity;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.eventbus.api.Event;

/** Non-cancellable server notifications for one endpoint, not a commitment of the pair. */
public abstract class PortalEndpoint extends Event {
    public final PortalEntity portal;

    private PortalEndpoint(PortalEntity portal) {
        this.portal = portal;
    }

    /**
     * At the end of configure, before tickets and world admission. The partner may still
     * be a placeholder. Admission can fail without remove, and loading NBT does not configure.
     * Use {@link PortalLifecycle.Ready} for a paid, registered gun pair.
     */
    public static final class Configured extends PortalEndpoint {
        public Configured(PortalEntity portal) { super(portal); }
    }

    /**
     * Before explicit removal can close or unregister this endpoint. The partner may be
     * absent. Vanilla chunk untracking can bypass remove entirely. Use Forge's entity
     * join and leave events for loaded-world indexes.
     */
    public static final class Removing extends PortalEndpoint {
        public final Entity.RemovalReason reason;

        public Removing(PortalEntity portal, Entity.RemovalReason reason) {
            super(portal);
            this.reason = reason;
        }
    }
}
