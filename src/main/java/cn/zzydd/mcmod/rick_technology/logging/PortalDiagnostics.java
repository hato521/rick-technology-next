package cn.zzydd.mcmod.rick_technology.logging;

import cn.zzydd.mcmod.rick_technology.Diagnostics;
import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import cn.zzydd.mcmod.rick_technology.api.PortalFluidTransferEvent;
import cn.zzydd.mcmod.rick_technology.api.PortalLifecycle;
import cn.zzydd.mcmod.rick_technology.api.PortalFire;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Trace the same authoritative outcomes consumed by extensions, including a cold request resuming.
 * Emission is tied to lifecycle changes; standing against a portal never polls the file. */
@Mod.EventBusSubscriber(modid = RickPortalTechnology.MOD_ID)
public final class PortalDiagnostics {
    private PortalDiagnostics() {}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void request(PortalLifecycle.Requested event) {
        if (Diagnostics.isDetailed()) Diagnostics.debug("PORTAL_REQUEST id={} owner={} tier={} target={} rejected={}",
                event.id, event.player.getUUID(), event.gun.tier(), event.target, event.rejected());
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void prepare(PortalLifecycle.PreparingDestination event) {
        if (Diagnostics.isDetailed()) Diagnostics.debug("PORTAL_PREPARE id={} resumed={} target={} rejected={}",
                event.request.id, event.resumed, event.target, event.rejected());
    }

    @SubscribeEvent
    public static void charged(PortalLifecycle.Charged event) {
        if (Diagnostics.isDetailed()) Diagnostics.debug("PORTAL_CHARGED id={} receipt={}", event.request.id, event.receipt);
    }

    @SubscribeEvent
    public static void paired(PortalLifecycle.Ready event) {
        if (Diagnostics.isDetailed()) Diagnostics.info("PORTAL_PAIRED id={} source={} destination={}",
                event.request.id, event.source.getUUID(), event.destination.getUUID());
    }

    @SubscribeEvent
    public static void finished(PortalLifecycle.Finished event) {
        if (Diagnostics.isDetailed()) Diagnostics.debug("PORTAL_REQUEST_FINISHED id={} opened={} reason={}",
                event.request.id, event.opened, event.reason);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void result(PortalFire.Result event) {
        if (Diagnostics.isDetailed()) Diagnostics.debug("PORTAL_FIRE_RESULT owner={} hand={} id={} reason={} handled={}",
                event.player.getUUID(), event.hand, event.request == null ? null : event.request.id,
                event.reason, event.handled);
    }

    @SubscribeEvent
    public static void traversed(PortalLifecycle.Traversed event) {
        if (Diagnostics.isDetailed()) Diagnostics.info("PORTAL_TRAVERSED pair={} traveller={} from={} to={}",
                event.source.pairId(), event.traveller.getUUID(), event.source.level().dimension().location(),
                event.destination.level().dimension().location());
    }

    @SubscribeEvent
    public static void closed(PortalLifecycle.Closed event) {
        if (!Diagnostics.isDetailed() || event.close.endpoints.isEmpty()) return;
        // 【迁移】 LEGACY_1_0_1_MIGRATION: emitted at the safe-close decision, never per animation tick.
        String message = event.close.reason == PortalLifecycle.CloseReason.LEGACY_1_0_1_MIGRATION
                ? "【迁移】 PORTAL_CLOSED pair={} reason={} formed={} endpoints={}"
                : "PORTAL_CLOSED pair={} reason={} formed={} endpoints={}";
        Diagnostics.info(message, event.close.endpoints.get(0).pairId(), event.close.reason,
                event.close.fullyFormed, event.close.endpoints.size());
    }

    @SubscribeEvent
    public static void fluid(PortalFluidTransferEvent event) {
        if (Diagnostics.isDetailed()) Diagnostics.debug("FLUID_TRANSFER owner={} movedToGun={} balance={}",
                event.player.getUUID(), event.movedToGun, event.balance);
    }
}
