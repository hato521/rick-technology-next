package cn.zzydd.mcmod.rick_technology.portal;

import cn.zzydd.mcmod.rick_technology.Diagnostics;
import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import cn.zzydd.mcmod.rick_technology.network.PortalPeekInput;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.RelativeMovement;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingKnockBackEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.EntityItemPickupEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.entity.player.PlayerXpEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Server-thread state. A waiting contact does not create a head or a view session. */
@Mod.EventBusSubscriber(modid = RickPortalTechnology.MOD_ID)
public final class PortalPeek {
    public static final int FORWARD = 1;
    public static final int LEFT = 2;
    public static final int BACK = 4;
    public static final int RIGHT = 8;
    public static final int SNEAK = 16;
    public static final int JUMP = 32;
    public static final int INPUT_MASK = 63;
    private static final int DIRECTIONS = FORWARD | LEFT | BACK | RIGHT;
    private static final int ENTER_KEYS = FORWARD | LEFT | RIGHT;
    private static final int INPUT_TIMEOUT = 15;
    private static final double EPSILON = 1e-6;
    private static final Vec3 EYE_OFFSET = new Vec3(0, .10, 0);
    private static final Map<ServerPlayer, Input> INPUTS = new IdentityHashMap<>();
    private static final Map<ServerPlayer, Anchor> CONTACTS = new IdentityHashMap<>();
    private static final List<Listener> LISTENERS = new ArrayList<>();

    private PortalPeek() {}

    public interface Listener {
        default void updated(Session session) {}
        default void ended(Session session) {}
    }

    public record Session(UUID id, ServerPlayer player, PortalEntity source, PortalEntity target,
                          Vec3 contact, Vec3 head, Vec3 eye, Vec3 entrySide, Vec3 exitNormal, Vec3 bodyLook,
                          boolean viewReady, Vec3 surfacePoint, double exitStroke, int extensionStartedAt) {
        public Vec3 mapDirection(Vec3 direction) {
            return rotate(direction, entrySide.scale(-1), exitNormal);
        }

        public Vec3 unmapDirection(Vec3 direction) {
            return rotate(direction, exitNormal, entrySide.scale(-1));
        }

        public Vec3 look() {
            return exitLook(bodyLook, entrySide, exitNormal);
        }
    }

    public static Vec3 clampLook(Vec3 look, Vec3 exitNormal, Vec3 mappedX, Vec3 mappedZ) {
        if (Math.abs(exitNormal.y) > .5) {
            // On a floor or ceiling the forward half-space is vertical. Preserve both
            // tangential components of the mapped ray, including side approaches.
            double outward = look.dot(exitNormal);
            if (outward >= 0) return look;
            Vec3 edge = look.subtract(exitNormal.scale(outward));
            if (edge.lengthSqr() > 1e-10) return edge.normalize();
            // Looking exactly back through the plane has no tangent to preserve.
            return Math.abs(mappedZ.dot(exitNormal)) < .5 ? mappedZ : mappedX;
        }
        Vec3 horizontal = new Vec3(look.x, 0, look.z);
        Vec3 forward = new Vec3(exitNormal.x, 0, exitNormal.z);
        if (horizontal.dot(forward) >= 0) return look;
        Vec3 tangent = new Vec3(forward.z, 0, -forward.x);
        if (horizontal.dot(tangent) < 0) tangent = tangent.reverse();
        double width = horizontal.length();
        return new Vec3(tangent.x * width, look.y, tangent.z * width).normalize();
    }

    private static final class Input {
        int keys, updated;
        PortalPeekContact.Lens lens = PortalPeekContact.Lens.STANDARD;
        Vec3 from = Vec3.ZERO, to = Vec3.ZERO;
        int acceptedAt = -2;
    }

    private static final class Anchor {
        final PortalEntity source;
        final Vec3 side;
        final boolean wall;
        final UUID id = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        final double initialScale;
        final Vec3 initialCenter;
        Vec3 feet;
        Vec3 exitNormal;
        Vec3 visibleEntry;
        Vec3 force = Vec3.ZERO;
        int forceUntil = -1;
        int inheritedKeys;
        int pressingTicks, lastSideMove = -2, nextViewAttempt, nextGeometryAttempt;
        int nextConnectionAttempt;
        boolean reportedBlockedHead;
        boolean correcting;
        Session session;

        Anchor(PortalPeekContact.Hit hit, Vec3 feet, int keys) {
            source = hit.portal();
            side = hit.side();
            wall = hit.wall();
            initialScale = source.visualScale(0);
            initialCenter = source.apertureCenter(0);
            this.feet = feet;
            inheritedKeys = keys & DIRECTIONS;
        }
    }

    public static void addListener(Listener listener) { LISTENERS.add(listener); }

    public static Session session(ServerPlayer player) {
        Anchor anchor = CONTACTS.get(player);
        return anchor == null ? null : anchor.session;
    }

    public static List<Session> sessions(PortalEntity endpoint) {
        return CONTACTS.values().stream().map(anchor -> anchor.session)
                .filter(session -> session != null && session.source().pairId().equals(endpoint.pairId())
                        && session.player().server == ((ServerLevel)endpoint.level()).getServer()).toList();
    }

    public static boolean isObserving(ServerPlayer player) { return CONTACTS.containsKey(player); }

    public static void ready(ServerPlayer player, UUID sessionId) {
        Anchor anchor = CONTACTS.get(player);
        if (anchor == null || anchor.session == null || !anchor.sessionId.equals(sessionId) || anchor.session.viewReady()) return;
        if (!valid(player, anchor) || player.position().distanceToSqr(anchor.feet) > 1e-5) {
            end(player);
            return;
        }
        checkReady(player, anchor);
        if (CONTACTS.get(player) != anchor || anchor.session == null || !anchor.sessionId.equals(sessionId)) return;
        Session session = anchor.session;
        var target = session.target();
        if (!(target.level() instanceof ServerLevel level) || target.isRemoved()
                || level.getChunkSource().getChunkNow(target.chunkPosition().x, target.chunkPosition().z) == null) {
            end(player);
            return;
        }
        if (!publish(player, anchor, session.target(), true)) { viewFailed(player, sessionId); return; }
        Diagnostics.debug("PORTAL_PEEK_READY pair={} player={} session={}", anchor.source.pairId(), player.getUUID(), sessionId);
    }

    public static void viewFailed(ServerPlayer player, UUID sessionId) {
        Anchor anchor = CONTACTS.get(player);
        if (anchor == null || anchor.session == null || !anchor.sessionId.equals(sessionId)) return;
        // Stale view messages must never arm the next head. Keep the original body/old W lock
        // while the viewport recovers. A later eligible attempt gets a fresh head UUID.
        anchor.nextViewAttempt = player.server.getTickCount() + 60;
        anchor.inheritedKeys |= keys(player) & DIRECTIONS;
        anchor.pressingTicks = 0;
        endSession(player, anchor);
        anchor.sessionId = UUID.randomUUID();
    }

    public static void end(ServerPlayer player) {
        Anchor anchor = CONTACTS.remove(player);
        if (anchor == null) return;
        if (player.connection != null && player.connection.isAcceptingMessages())
            PortalPeekInput.contact(player, anchor.id, -1, false, false);
        endSession(player, anchor);
    }

    private static void endSession(ServerPlayer player, Anchor anchor) {
        Session session = anchor.session;
        if (session == null) return;
        anchor.session = null;
        // A hit from an old remote proxy cannot be forwarded after the accepted retracting move.
        for (Listener listener : LISTENERS) listener.ended(session);
        Diagnostics.debug("PORTAL_PEEK_END pair={} player={} session={}", anchor.source.pairId(), player.getUUID(), session.id());
    }

    public static void input(ServerPlayer player, int flags) {
        input(player, flags, PortalPeekContact.Lens.STANDARD);
    }

    public static void input(ServerPlayer player, int flags, PortalPeekContact.Lens lens) {
        Input input = INPUTS.computeIfAbsent(player, ignored -> new Input());
        int before = input.keys;
        input.keys = flags & INPUT_MASK;
        // 同刻内按下再松开也算反悔，不能只在门就绪时检查当前姿态。
        if ((input.keys & ~before & SNEAK) != 0) PortalPairService.cancelFloorShot(player);
        input.lens = lens;
        input.updated = player.server.getTickCount();
        Anchor anchor = CONTACTS.get(player);
        if (anchor != null) {
            anchor.inheritedKeys &= input.keys;
            if ((input.keys & ENTER_KEYS & ~anchor.inheritedKeys) == 0) anchor.pressingTicks = 0;
            // Handle the down edge here: a press and release may both arrive before the next tick.
            if ((input.keys & ~before & FORWARD) != 0 && anchor.session != null && anchor.session.viewReady()
                    && valid(player, anchor) && touchingLocked(anchor, player.getBoundingBox())) {
                Vec3 center = player.getBoundingBox().getCenter();
                PortalTeleportService.tryTeleport(player, anchor.source, center.add(anchor.side.scale(.01)));
            }
        }
    }

    static int keys(ServerPlayer player) {
        Input input = INPUTS.get(player);
        return input == null || player.server.getTickCount() - input.updated > INPUT_TIMEOUT ? 0 : input.keys;
    }

    private static PortalPeekContact.Lens lens(ServerPlayer player) {
        Input input = INPUTS.get(player);
        return input == null ? PortalPeekContact.Lens.STANDARD : input.lens;
    }

    static boolean movement(ServerPlayer player, Vec3 previousFeet, List<PortalEntity> nearby, UUID lockedExit) {
        Anchor anchor = CONTACTS.get(player);
        if (anchor != null) return lockedMovement(player, anchor, previousFeet);
        int keys = keys(player);
        if ((keys & SNEAK) == 0 || !player.isShiftKeyDown() || !PortalPeekContact.walking(player)) return false;
        Vec3 step = player.position().subtract(previousFeet);
        Input input = INPUTS.get(player);
        input.from = previousFeet;
        input.to = player.position();
        input.acceptedAt = player.server.getTickCount();
        return considerMovement(player, previousFeet, step, nearby, lockedExit, keys, false);
    }

    static boolean refreshFloorContact(ServerPlayer player, List<PortalEntity> nearby, UUID lockedExit) {
        Input input = INPUTS.get(player);
        int keys = keys(player);
        if (input == null || (keys & SNEAK) == 0 || !player.isShiftKeyDown() || !PortalPeekContact.walking(player)
                || player.server.getTickCount() - input.acceptedAt > 1 || !input.to.equals(player.position())) return false;
        // Only recheck admitted movement while the newly expanded floor overlaps it. This
        // precedes the ordinary frozen floor wait, which could otherwise consume the same step.
        return considerMovement(player, input.from, input.to.subtract(input.from), nearby, lockedExit, keys, true);
    }

    private static boolean considerMovement(ServerPlayer player, Vec3 previousFeet, Vec3 step, List<PortalEntity> nearby,
                                             UUID lockedExit, int keys, boolean recheckFloor) {
        AABB from = player.getDimensions(Pose.CROUCHING).makeBoundingBox(previousFeet);
        Vec3 controls = PortalPeekContact.approachControls(keys, player.getYRot());
        var hit = PortalPeekContact.first(player, from, step, controls, player.getLookAngle(), lens(player), nearby, lockedExit, recheckFloor);
        if (hit == null) return false;
        Vec3 contactFeet = previousFeet.add(step.scale(hit.time()));
        Anchor anchor = new Anchor(hit, contactFeet, keys);
        CONTACTS.put(player, anchor);
        PortalPairService.cancelFloorShot(player);
        hit.portal().finishFloorStep(player);
        player.stopUsingItem();
        if (player.containerMenu != player.inventoryMenu) player.closeContainer();
        fixPosition(player, anchor, contactFeet);
        player.setPose(Pose.CROUCHING);
        boolean front = hit.side().dot(Vec3.atLowerCornerOf(hit.portal().normal().getNormal())) > 0;
        if (player.connection != null && player.connection.isAcceptingMessages())
            PortalPeekInput.contact(player, anchor.id, hit.portal().getId(), front, hit.wall());
        checkReady(player, anchor);
        return true;
    }

    private static boolean lockedMovement(ServerPlayer player, Anchor anchor, Vec3 previousFeet) {
        if (!valid(player, anchor)) {
            end(player);
            return false;
        }
        Vec3 step = player.position().subtract(previousFeet);
        if (step.lengthSqr() < EPSILON * EPSILON) return true;
        double forward = step.dot(anchor.side);
        var source = anchor.source;
        int tick = player.server.getTickCount();
        boolean pushed = tick <= anchor.forceUntil && step.dot(anchor.force) > EPSILON;
        if (pushed && forward < -EPSILON && anchor.session != null
                && touchingLocked(anchor, player.getDimensions(Pose.CROUCHING).makeBoundingBox(previousFeet))) {
            // Use the original traversal check and its scoped policies. A blocked exit never
            // cancels the incoming damage, even if the body cannot follow the knockback.
            Vec3 startCenter = player.getBoundingBox().getCenter().subtract(step);
            if (PortalTeleportService.tryTeleport(player, source, startCenter)
                    == PortalTeleportService.TraversalResult.TELEPORTED) return true;
            fixPosition(player, anchor, previousFeet);
            return true;
        }

        int keys = keys(player);
        Vec3 controls = PortalPeekContact.controls(keys & ~(anchor.inheritedKeys & FORWARD), player.getYRot());
        boolean jumping = (keys & JUMP) != 0;
        boolean intentional = controls.lengthSqr() > EPSILON && step.dot(controls) > EPSILON || jumping;
        Vec3 bounded = step;
        if (!pushed && !intentional) bounded = Vec3.ZERO;
        else if (forward < 0) bounded = step.subtract(anchor.side.scale(forward));

        Vec3 feet = previousFeet.add(bounded);
        if (bounded.lengthSqr() > EPSILON * EPSILON
                && !touchingLocked(anchor, player.getDimensions(Pose.CROUCHING).makeBoundingBox(feet))) {
            // Evaluate retreat before publishing anything to the head or client. In particular,
            // an attack occurring later in this same server tick must no longer hit this head ID.
            end(player);
            return true;
        }
        if (forward > EPSILON) anchor.pressingTicks = 0;
        if (bounded.lengthSqr() > EPSILON * EPSILON) anchor.lastSideMove = tick;
        anchor.feet = feet;
        fixPosition(player, anchor, feet);
        Session session = anchor.session;
        if (session != null) checkReady(player, anchor);
        return true;
    }

    private static boolean touchingLocked(Anchor anchor, AABB body) {
        PortalEntity source = anchor.source;
        // A protected opening follows this head. Its changing visual centre must not itself
        // erase the existing contact. The player's own retreat still leaves the original plane.
        if (source.usesShapedClose() || source.phase() == PortalEntity.PHASE_CLOSING && !source.hasClosingPassage())
            return PortalPeekContact.touching(source, anchor.initialCenter, body, anchor.initialScale, anchor.wall);
        return PortalPeekContact.touching(source, body, source.visualScale(0), anchor.wall);
    }

    private static void fixPosition(ServerPlayer player, Anchor anchor, Vec3 feet) {
        if (player.position().distanceToSqr(feet) < EPSILON * EPSILON) return;
        anchor.correcting = true;
        try {
            // Only correct the feet. Vanilla subtracts the server angles for these flags,
            // leaving the client's mouse input since its last movement packet intact.
            player.connection.teleport(feet.x, feet.y, feet.z, player.getYRot(), player.getXRot(), RelativeMovement.ROTATION);
        } finally {
            anchor.correcting = false;
        }
    }

    public static void externalTeleport(ServerPlayer player) {
        Anchor anchor = CONTACTS.get(player);
        if (anchor != null && anchor.correcting) return;
        Input input = INPUTS.get(player);
        if (input != null) input.acceptedAt = -2;
        PortalPairService.cancelFloorShot(player);
        end(player);
    }

    public static void externalMovement(ServerPlayer player, boolean pushed) {
        Anchor anchor = CONTACTS.get(player);
        if (anchor == null || anchor.correcting) return;
        if (pushed) force(player, player.position().subtract(anchor.feet));
        lockedMovement(player, anchor, anchor.feet);
    }

    public static void force(ServerPlayer player, Vec3 impulse) {
        Anchor anchor = CONTACTS.get(player);
        if (anchor == null || impulse.lengthSqr() <= EPSILON * EPSILON) return;
        anchor.force = impulse.normalize();
        anchor.forceUntil = player.server.getTickCount() + 8;
    }

    static void tick(MinecraftServer server) {
        int now = server.getTickCount();
        for (var entry : List.copyOf(CONTACTS.entrySet())) {
            ServerPlayer player = entry.getKey();
            if (player.server != server) continue;
            Anchor anchor = entry.getValue();
            if (!valid(player, anchor) || player.position().distanceToSqr(anchor.feet) > 1e-5) {
                end(player);
                continue;
            }
            checkReady(player, anchor);
            if (anchor.session == null || !anchor.session.viewReady()) continue;
            if (!touchingLocked(anchor, player.getBoundingBox())) {
                anchor.pressingTicks = 0;
                continue;
            }
            int keys = keys(player) & ~anchor.inheritedKeys;
            boolean alongLeft = (keys & LEFT) != 0 && direction(player, LEFT, anchor) <= EPSILON;
            boolean alongRight = (keys & RIGHT) != 0 && direction(player, RIGHT, anchor) <= EPSILON;
            boolean sideMoves = (alongLeft || alongRight) && (anchor.lastSideMove >= now - 1
                    || Math.min((keys & LEFT) != 0 ? direction(player, LEFT, anchor) : 0,
                    (keys & RIGHT) != 0 ? direction(player, RIGHT, anchor) : 0) < -EPSILON);
            Vec3 total = PortalPeekContact.controls(keys, player.getYRot());
            boolean allowed = total.lengthSqr() > EPSILON && total.dot(anchor.side) <= EPSILON && sideMoves;
            anchor.pressingTicks = allowed ? anchor.pressingTicks + 1 : 0;
            if (anchor.pressingTicks == 2) {
                Vec3 center = player.getBoundingBox().getCenter();
                PortalTeleportService.tryTeleport(player, anchor.source, center.add(anchor.side.scale(.01)));
            }
        }
    }

    private static double direction(ServerPlayer player, int key, Anchor anchor) {
        Vec3 heading = PortalPeekContact.controls(key, player.getYRot());
        if (anchor.source.normal().getAxis().isVertical()) {
            // Walking toward a horizontal face follows the pitched gaze, while lateral steps
            // are still interpreted on its face. S remains available to walk off a rim.
            return key == FORWARD ? player.getLookAngle().dot(anchor.side) : 0;
        }
        return heading.dot(anchor.side);
    }

    private static boolean valid(ServerPlayer player, Anchor anchor) {
        return PortalPeekContact.walking(player) && player.level() == anchor.source.level() && !anchor.source.isRemoved();
    }

    private static void checkReady(ServerPlayer player, Anchor anchor) {
        var source = anchor.source;
        var target = PortalPairService.partner(source);
        Session previous = anchor.session;
        if (previous != null && (target != previous.target() || target.isRemoved()
                || player.server.getLevel(target.level().dimension()) != target.level())) {
            end(player);
            return;
        }
        if (previous != null && (source.phase() == PortalEntity.PHASE_CLOSING && !source.hasClosingPassage()
                || target.phase() == PortalEntity.PHASE_CLOSING && !target.hasClosingPassage())) {
            publish(player, anchor, target, previous.viewReady());
            return;
        }
        if (source.pairSealed()) { end(player); return; }
        if (previous == null) {
            int keys = keys(player);
            if (target == null || !source.transmissionEnabled() || !target.transmissionEnabled()) return;
            if ((keys & SNEAK) == 0 || !player.isShiftKeyDown()) {
                if ((keys & FORWARD & ~anchor.inheritedKeys) != 0 && direction(player, FORWARD, anchor) < -EPSILON) end(player);
                return;
            }
            if (player.server.getTickCount() < anchor.nextViewAttempt) return;
            anchor.visibleEntry = PortalPeekContact.visiblePoint(player, source, source.visualScale(0), player.getEyePosition(),
                    player.getLookAngle(), lens(player), player.getBoundingBox());
            if (anchor.visibleEntry == null) return;
        }
        Vec3 exit = PortalTeleportService.peekExit(player, source, target, anchor.side, anchor.exitNormal);
        if (exit != null) anchor.exitNormal = exit;
        if (exit == null || !publish(player, anchor, target, previous != null && previous.viewReady())) {
            if (previous != null) viewFailed(player, previous.id());
            return;
        }
        if (previous == null) Diagnostics.debug("PORTAL_PEEK_BEGIN pair={} player={} session={} feet={}",
                source.pairId(), player.getUUID(), anchor.sessionId, anchor.feet);
    }

    private static boolean publish(ServerPlayer player, Anchor anchor, PortalEntity target, boolean ready) {
        AABB body = player.getDimensions(Pose.CROUCHING).makeBoundingBox(anchor.feet);
        PortalEntity source = anchor.source;
        boolean maintainContact = source.presentationClosing();
        Vec3 contact = maintainContact ? PortalPeekContact.contactPoint(source, anchor.initialCenter, body, anchor.initialScale)
                : PortalPeekContact.contactPoint(source, body, source.visualScale(0));
        double crouchedEye = player.getStandingEyeHeight(Pose.CROUCHING, player.getDimensions(Pose.CROUCHING));
        Vec3 relativeEye = anchor.feet.add(0, crouchedEye, 0).subtract(source.position());
        Vec3 tangent = relativeEye.subtract(anchor.side.scale(relativeEye.dot(anchor.side)));
        Vec3 exit = anchor.exitNormal;
        Vec3 mapped = rotate(tangent, anchor.side.scale(-1), exit).subtract(EYE_OFFSET);
        // The eye offset contributes to the old mapped head's tangent only. On a floor or
        // ceiling it must not change the fluid-to-head gap along the exit normal.
        Vec3 projected = target.position().add(mapped.subtract(exit.scale(mapped.dot(exit))));
        Vec3 surfacePoint = PortalPeekSurface.attachmentPoint(target, projected);
        Vec3 bodyLook = player.getLookAngle();
        Vec3 look = exitLook(bodyLook, anchor.side, exit);
        int tick = player.server.getTickCount();
        int started = anchor.session != null && anchor.session.viewReady() ? anchor.session.extensionStartedAt() : tick;
        float progress = ready ? (tick - started) / (float)PortalPeekSurface.EXTEND_TICKS : 0;
        double stroke = PortalPeekSurface.stroke(progress);
        Vec3 head = PortalTeleportService.findPeekHead(player, target, surfacePoint, look, exit, stroke);
        Vec3 entryForward = anchor.side.scale(-1);
        Vec3 eye = anchor.feet.add(0, crouchedEye, 0);
        Vec3 prior = anchor.session == null ? null : anchor.session.surfacePoint();
        PortalPeekWindow window = new PortalPeekWindow(player, source, target, entryForward, exit, eye, prior);
        boolean originalClear = head != null && window.exposed(surfacePoint);
        if (!originalClear || !window.clearConnection(anchor.visibleEntry, prior, surfacePoint)) {
            head = null;
            // A wall can separate two individually exposed points. Keep the validated head
            // while checking the expensive polygon connection at most once per half second.
            if ((!originalClear || tick < anchor.nextConnectionAttempt) && prior != null && window.exposed(prior)) {
                head = PortalTeleportService.findPeekHead(player, target, prior, look, exit, stroke);
                if (head != null) surfacePoint = prior;
            }
            if (head == null) {
                if (tick < anchor.nextGeometryAttempt) return false;
                Vec3 selected = window.nearest(surfacePoint, prior, anchor.visibleEntry, look);
                head = selected == null || !window.exposed(selected) ? null
                        : PortalTeleportService.findPeekHead(player, target, selected, look, exit, stroke);
                if (head == null) {
                    if (!anchor.reportedBlockedHead) {
                        Diagnostics.debug("PORTAL_PEEK_BLOCKED_HEAD pair={} player={} projected={} visibleEntry={} selected={}",
                                source.pairId(), player.getUUID(), surfacePoint, anchor.visibleEntry, selected);
                        anchor.reportedBlockedHead = true;
                    }
                    anchor.nextGeometryAttempt = tick + 4;
                    return false;
                }
                surfacePoint = selected;
                anchor.nextConnectionAttempt = tick + 10;
                if (prior == null || prior.distanceToSqr(selected) > EPSILON * EPSILON) {
                    Diagnostics.debug("PORTAL_PEEK_REDIRECT pair={} player={} surface={}", source.pairId(), player.getUUID(), selected);
                }
            }
        }
        anchor.reportedBlockedHead = false;
        Session session = new Session(anchor.sessionId, player, source, target, contact, head, head.add(EYE_OFFSET),
                anchor.side, exit, bodyLook, ready, surfacePoint, stroke, ready ? started : -1);
        if (session.equals(anchor.session)) return true;
        anchor.session = session;
        for (Listener listener : LISTENERS) listener.updated(session);
        return true;
    }

    private static Vec3 exitLook(Vec3 look, Vec3 entrySide, Vec3 exitNormal) {
        Vec3 goingIn = entrySide.scale(-1);
        return clampLook(rotate(look, goingIn, exitNormal), exitNormal,
                rotate(new Vec3(1, 0, 0), goingIn, exitNormal), rotate(new Vec3(0, 0, 1), goingIn, exitNormal));
    }

    private static Vec3 rotate(Vec3 direction, Vec3 correspondingSource, Vec3 correspondingTarget) {
        Vec3 sourceRight = right(correspondingSource), targetRight = right(correspondingTarget);
        return targetRight.scale(direction.dot(sourceRight))
                .add(correspondingTarget.cross(targetRight).scale(direction.dot(correspondingSource.cross(sourceRight))))
                .add(correspondingTarget.scale(direction.dot(correspondingSource)));
    }

    private static Vec3 right(Vec3 normal) {
        return Math.abs(normal.y) > .5 ? new Vec3(1, 0, 0) : new Vec3(normal.z, 0, -normal.x);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void knockback(LivingKnockBackEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && event.getStrength() > 0)
            force(player, new Vec3(-event.getRatioX(), 0, -event.getRatioZ()));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void explosion(ExplosionEvent.Detonate event) {
        Vec3 center = event.getExplosion().getPosition();
        for (var entity : event.getAffectedEntities())
            if (entity instanceof ServerPlayer player) force(player, player.getEyePosition().subtract(center));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void death(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) end(player);
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            PortalPairService.cancelFloorShot(player);
            end(player);
            INPUTS.remove(player);
        }
    }

    @SubscribeEvent
    public static void changedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            PortalPairService.cancelFloorShot(player);
            end(player);
            INPUTS.remove(player);
        }
    }

    @SubscribeEvent
    public static void serverStopped(ServerStoppedEvent event) {
        for (ServerPlayer player : List.copyOf(CONTACTS.keySet())) if (player.server == event.getServer()) end(player);
        INPUTS.keySet().removeIf(player -> player.server == event.getServer());
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void interact(PlayerInteractEvent event) {
        if (event.isCancelable() && event.getEntity() instanceof ServerPlayer player && isObserving(player))
            event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void attack(AttackEntityEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && isObserving(player)) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void pickup(EntityItemPickupEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && isObserving(player)) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void pickupExperience(PlayerXpEvent.PickupXp event) {
        if (event.getEntity() instanceof ServerPlayer player && isObserving(player)) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void breakBlock(BlockEvent.BreakEvent event) {
        if (event.getPlayer() instanceof ServerPlayer player && isObserving(player)) event.setCanceled(true);
    }
}
