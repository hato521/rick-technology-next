package cn.zzydd.mcmod.rick_technology.api;

import cn.zzydd.mcmod.rick_technology.item.gun.*;
import cn.zzydd.mcmod.rick_technology.portal.PortalPairService.OpenResult;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.eventbus.api.Event;
import javax.annotation.Nullable;
import java.util.*;
import java.util.function.Consumer;

/** Named target selection and routing on the logical server. Suggestions can only fill an empty
 * selection. Explicit choices are ordered by their server-side intent generation; emergency wins. */
public final class PortalFire {
    private PortalFire() {}
    public enum Kind { AUTOMATIC, EXPLICIT, EMERGENCY }
    public static final class Intent extends Event {
        public final ServerPlayer player;
        public final ItemStack stack;
        private Kind kind;
        private long generation;
        private PortalGunData.Target target;
        public Intent(ServerPlayer player, ItemStack stack, @Nullable PortalGunData.Target selected) {
            this.player = player; this.stack = stack; this.target = selected;
            if (selected != null) kind = Kind.EXPLICIT;
        }
        public void offer(Kind candidate, long sequence, PortalGunData.Target value) {
            if (kind == null || candidate.ordinal() > kind.ordinal()
                    || candidate == kind && candidate != Kind.AUTOMATIC && sequence > generation) {
                target = Objects.requireNonNull(value); kind = candidate; generation = sequence;
            }
        }
        @Nullable public PortalGunData.Target target() { return target; }
        public boolean emergency() { return kind == Kind.EMERGENCY; }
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
    /** Routers may resolve a provider's logical target on actual fire; unclaimed targets are
     * forwarded once to the next listener. Native validation still owns the final destination. */
    public static final class Route extends Event {
        public final ServerPlayer player;
        public final ItemStack stack;
        public final InteractionHand hand;
        private final List<Router> routers = new ArrayList<>();
        public Route(ServerPlayer player, ItemStack stack, InteractionHand hand) {
            this.player = player; this.stack = stack; this.hand = hand;
        }
        public void append(Router router) { routers.add(Objects.requireNonNull(router)); }
        public OpenResult open(PortalGunData.Target target, Consumer<Boolean> completion, Opener nativeOpen) {
            Opener next = nativeOpen;
            for (int i = routers.size()-1; i >= 0; --i) {
                Router router = routers.get(i);
                Opener following = next;
                next = (value, done) -> router.open(value, done, following);
            }
            return next.open(target, completion);
        }
    }
}

