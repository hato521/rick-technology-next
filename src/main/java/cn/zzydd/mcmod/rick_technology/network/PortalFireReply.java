package cn.zzydd.mcmod.rick_technology.network;

import cn.zzydd.mcmod.rick_technology.api.PortalFire;
import cn.zzydd.mcmod.rick_technology.api.PortalFire.Reason;
import cn.zzydd.mcmod.rick_technology.api.PortalLifecycle;
import cn.zzydd.mcmod.rick_technology.api.PortalLifecycle.Requested;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem;
import cn.zzydd.mcmod.rick_technology.portal.PortalPairService;
import cn.zzydd.mcmod.rick_technology.portal.PortalPairService.OpenResult;
import cn.zzydd.mcmod.rick_technology.portal.PortalShotSettings;
import cn.zzydd.mcmod.rick_technology.waypoint.PlayerPortalTarget;
import net.minecraft.network.chat.Component;

import java.util.UUID;
import java.util.function.Consumer;

/** One logical-server input. A provider may finish inside open(), on its return, or later.
 * Once a native request exists, only its actual finalizer can establish the outcome. */
final class PortalFireReply implements Consumer<Boolean>, PortalFire.Opener {
    private final PortalFire.Route route;
    private final PortalGunItem gun;
    private final PortalGunData.Target selected;
    private final boolean emergency;
    private final PortalShotSettings settings;
    private final UUID waypoint;
    private Requested request;
    private boolean terminal, deferred, nativeOpened;

    PortalFireReply(PortalFire.Route route, PortalGunItem gun, PortalGunData.Target selected, boolean emergency) {
        this.route = route;
        this.gun = gun;
        this.selected = selected;
        this.emergency = emergency;
        settings = PortalShotSettings.capture(route.player, gun.tier());
        waypoint = route.panel ? PlayerPortalTarget.waypoint(route.player, selected) : null;
    }

    @Override public OpenResult open(PortalGunData.Target resolved, Consumer<Boolean> callback) {
        if (terminal || request != null || !current()) return OpenResult.FAILED;
        boolean same = selected.equals(resolved);
        request = new Requested(route.player, route.stack, gun, resolved, route.hand, emergency, settings, route, same);
        if (same) request.waypoint = waypoint;
        OpenResult result = PortalPairService.open(request, callback);
        // Some routers both return the synchronous result and invoke their completion. The
        // native handler must still apply the cooldown exactly once for a committed hot pair.
        nativeOpened = result == OpenResult.OPENED;
        return result;
    }

    private boolean current() {
        return route.current() && (!deferred || route.player.server.getPlayerList().getPlayer(route.player.getUUID()) == route.player);
    }

    /** A synchronous callback can already have settled the shot. Do not then display "generating". */
    void returned(OpenResult result) {
        if (terminal) return;
        if (!current() && !nativeOpened) {
            finish(Reason.STALE, false);
            return;
        }
        if (request != null) {
            var finished = request.finished();
            if (finished == null) result = OpenResult.PREPARING;
            else result = finished.opened ? OpenResult.OPENED : OpenResult.FAILED;
        }
        switch (result) {
            case PREPARING -> {
                deferred = true;
                route.player.displayClientMessage(Component.translatable("message.rick_technology.portal_opened_generating"), true);
            }
            case OPENED -> finish(Reason.OPENED, false);
            case FAILED -> finish(request == null ? Reason.DENIED : request.finished().reason, false);
        }
    }

    @Override public void accept(Boolean success) {
        if (terminal || (nativeOpened && !deferred) || (request != null && request.finished() == null)) return;
        Reason reason;
        if (request != null && request.finished().opened) reason = Reason.OPENED;
        else if (!current()) reason = Reason.STALE;
        else if (GunScreenPacket.replyCancelled()) reason = Reason.CANCELLED;
        else if (request != null) reason = request.finished().reason;
        else reason = success ? Reason.OPENED : Reason.FAILED;
        finish(reason, true);
    }

    private void finish(Reason reason, boolean callback) {
        terminal = true;
        if (reason == Reason.OPENED && (!callback || nativeOpened)) ModNetworking.opened(route.player, route.stack);
        var event = PortalLifecycle.post(new PortalFire.Result(route.player, route.stack, route.hand,
                request, reason, route.hasFeedback()));
        if (!current() || reason == Reason.CANCELLED || reason == Reason.STALE || reason == Reason.BUSY) return;
        if (reason == Reason.OPENED) {
            if (!callback) route.player.displayClientMessage(Component.translatable("message.rick_technology.portal_opened"), true);
            return;
        }
        if (reason == Reason.INTERFERENCE && !event.handled) {
            GunScreenPacket.reject(route.player,route.stack,PortalLifecycle.ScreenBlock.JAMMED);
            HeldGunDisplays.interferenceNotice(route.player);
            return;
        }
        if (!event.handled) GunScreenPacket.reject(route.player, route.stack, switch (reason) {
            case NO_POWER -> PortalLifecycle.ScreenBlock.NO_POWER;
            case NO_FLUID -> PortalLifecycle.ScreenBlock.NO_FLUID;
            default -> PortalLifecycle.ScreenBlock.UNAVAILABLE;
        });
        Component notice = callback ? GunScreenPacket.failureNotice(null) : null;
        if (notice == null && !event.handled) {
            notice = switch (reason) {
                case NO_POWER -> Component.translatable("message.rick_technology.energy_low");
                case NO_FLUID -> Component.translatable("message.rick_technology.fluid_empty");
                case EXTERNAL_REQUIRES_YELLOW -> Component.translatable("message.rick_technology.external_requires_yellow");
                default -> event.genericFailureSuppressed() ? null : Component.translatable("message.rick_technology.portal_failed");
            };
        }
        if (notice != null) route.player.displayClientMessage(notice, true);
    }
}
