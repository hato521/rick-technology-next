package cn.zzydd.mcmod.rick_technology.api;

import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData;
import cn.zzydd.mcmod.rick_technology.portal.PortalPairService;
import cn.zzydd.mcmod.rick_technology.portal.PortalPairService.OpenResult;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.eventbus.api.Event;

import javax.annotation.Nullable;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/** Logical server only. Selection, routing and one final reply belong to the same input. */
public final class PortalFire {
    private PortalFire() {}
    public enum Kind { AUTOMATIC, EXPLICIT, EMERGENCY }

    // Only numbers survive an input. No strong reference to a player, a gun, or a provider's shot.
    private static final class Order { long choice, action; }
    private static final Map<ServerPlayer, Order> ORDERS = new WeakHashMap<>();
    private static final AtomicLong SEQUENCE = new AtomicLong();

    /** Stamp an explicit choice when the server accepts it, never when its lookup completes. */
    public static long nextSequence() { return SEQUENCE.incrementAndGet(); }

    /** Invalidate the old address and any deferred route before cancelling its pending entrance.
     * A synchronous cancellation listener can submit a newer choice. In that case the caller
     * must discard its own selection, even if its address compares equal. */
    public static boolean supersede(ServerPlayer player) {
        Order order = ORDERS.computeIfAbsent(player, ignored -> new Order());
        order.choice = nextSequence();
        long action = ++order.action;
        PortalPairService.cancelRequest(player);
        return action == order.action;
    }

    public static final class Intent extends Event {
        public final ServerPlayer player;
        public final ItemStack stack;
        private final Order order;
        /** Absent only for older callers constructing an Intent outside the native input handler. */
        @Nullable public final InteractionHand hand;
        private final PortalGunData.Target saved;
        private final long choice;
        private final long action;
        private boolean rejected;
        private Kind kind;
        private long generation;
        private PortalGunData.Target target;
        private Object source;
        private boolean panel;
        public Intent(ServerPlayer player, ItemStack stack, @Nullable PortalGunData.Target selected) {
            this(player, stack, selected, null);
        }
        public Intent(ServerPlayer player, ItemStack stack, @Nullable PortalGunData.Target selected,
                      @Nullable InteractionHand hand) {
            this.player = player; this.stack = stack; this.target = saved = selected; this.hand = hand;
            order = ORDERS.computeIfAbsent(player, ignored -> new Order());
            choice = generation = order.choice;
            action = order.action;
            if (selected != null) { kind = Kind.EXPLICIT; panel = true; }
        }
        public void offer(Kind candidate, long sequence, PortalGunData.Target value) {
            offer(candidate, sequence, value, null);
        }
        /** Source is an optional server-local token owned by the provider of this offer. It is
         * never written to the panel, a packet or a save. Even an equal address replaces its origin. */
        public void offer(Kind candidate, long sequence, PortalGunData.Target value, @Nullable Object source) {
            if (accepts(candidate, sequence)) {
                target = Objects.requireNonNull(value);
                kind = candidate; generation = sequence; this.source = source; panel = false;
            }
        }
        /** Check before consuming a lookup that might fail. A losing suggestion cannot veto the winner. */
        public boolean accepts(Kind candidate, long sequence) {
            Objects.requireNonNull(candidate);
            if (rejected || candidate == Kind.EXPLICIT && sequence < choice) return false;
            return kind == null || candidate.ordinal() > kind.ordinal()
                    || candidate == kind && candidate != Kind.AUTOMATIC && sequence > generation;
        }
        @Nullable public PortalGunData.Target target() { return target; }
        public boolean emergency() { return kind == Kind.EMERGENCY; }
        public boolean current() { return action == order.action; }
        /** A refusal before routing also retires older deferred feedback. White cooldown and
         * busy repeats leave the original request in charge, as does a rejected rescue. */
        public void refused() {
            if (current() && !emergency() && !PortalPairService.isPreparing(player)) ++order.action;
        }
        /** Input policy has already handled this refusal, including any specific player notice. */
        public void reject() { rejected = true; }
        public boolean rejected() { return rejected; }
    }
    public static final class Revalidate extends Event {
        public final PortalLifecycle.Requested request;
        @Nullable public PortalGunData.Target current;
        public Revalidate(PortalLifecycle.Requested request, PortalGunData.Target current) {
            this.request = request; this.current = current;
        }
    }
    @FunctionalInterface public interface Opener {
        OpenResult open(PortalGunData.Target target, Consumer<Boolean> completion);
    }
    @FunctionalInterface public interface Router {
        OpenResult open(PortalGunData.Target target, Consumer<Boolean> completion, Opener next);
    }

    /** Routers resolve provider addresses on actual fire. A rejected emergency does not take
     * ownership from an older, still valid shot. Ordinary repeats never reach this stage. */
    public static final class Route extends Event {
        public final ServerPlayer player;
        public final ItemStack stack;
        public final InteractionHand hand;
        @Nullable public final Object source;
        public final boolean panel;
        private final PortalGunData.Target saved;
        private final Order order;
        private long action;
        private boolean handled;
        // Bare servers have no router. The official addon installs one. Allocate a chain
        // only when another provider actually needs to continue through a second router.
        private Router first;
        private List<Router> following;
        public Route(ServerPlayer player, ItemStack stack, InteractionHand hand) {
            this.player = player; this.stack = stack; this.hand = hand;
            source = null; panel = true; saved = null;
            order = ORDERS.computeIfAbsent(player, ignored -> new Order());
            action = order.action;
        }
        public Route(Intent intent, InteractionHand hand) {
            player = intent.player; stack = intent.stack; this.hand = hand;
            source = intent.source; panel = intent.panel; saved = intent.saved;
            order = intent.order;
            action = intent.emergency() ? order.action : ++order.action;
        }
        void acceptEmergency() { action = ++order.action; }
        /** No provider needs to write a temporary coordinate into the panel to survive a cold load. */
        boolean unchangedPanel(@Nullable PortalGunData.Target now) {
            return !panel && Objects.equals(saved, now);
        }
        public boolean current() { return action == order.action; }
        /** A router has provided its own failure feedback for this shot, including a price refusal. */
        public void feedbackHandled() { handled = true; }
        public boolean hasFeedback() { return handled; }
        public void append(Router router) {
            Objects.requireNonNull(router);
            if (first == null) { first = router; return; }
            if (following == null) following = new ArrayList<>();
            following.add(router);
        }
        public OpenResult open(PortalGunData.Target target, Consumer<Boolean> completion, Opener nativeOpen) {
            if (first == null) return nativeOpen.open(target, completion);
            Opener next = nativeOpen;
            if (following != null) {
                for (int i = following.size()-1; i >= 0; --i) {
                    Router router = following.get(i);
                    Opener downstream = next;
                    next = (value, done) -> router.open(value, done, downstream);
                }
            }
            return first.open(target, completion, next);
        }
    }

    /** BUSY is another input during preparation. PREPARING itself is never a result. */
    public enum Reason {
        OPENED, CANCELLED, STALE, COOLDOWN, BUSY, NO_TARGET, EXTERNAL_REQUIRES_YELLOW,
        NO_POWER, NO_FLUID, OVERLOAD, INTERFERENCE, DENIED, PREPARATION_FAILED, FAILED
    }

    /** One terminal observation for a gun input, including refusals before Requested exists.
     * This event cannot change placement, payment or cooldown. A specific extension notice can
     * replace only the generic creation failure, never a localized dimension or resource error. */
    public static final class Result extends Event {
        public final ServerPlayer player;
        public final ItemStack stack;
        public final InteractionHand hand;
        @Nullable public final PortalLifecycle.Requested request;
        public final Reason reason;
        public final boolean handled;
        private boolean suppress;
        public Result(ServerPlayer player, ItemStack stack, InteractionHand hand,
                      @Nullable PortalLifecycle.Requested request, Reason reason, boolean handled) {
            this.player = player; this.stack = stack; this.hand = hand;
            this.request = request; this.reason = reason; this.handled = handled;
        }
        public void suppressGenericFailure() { suppress = true; }
        public boolean genericFailureSuppressed() { return handled || suppress; }
    }
}
