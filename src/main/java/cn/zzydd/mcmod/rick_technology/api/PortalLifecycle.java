package cn.zzydd.mcmod.rick_technology.api;

import cn.zzydd.mcmod.rick_technology.history.PortalHistoryEntry;
import cn.zzydd.mcmod.rick_technology.item.gun.*;
import cn.zzydd.mcmod.rick_technology.portal.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.Event;

import javax.annotation.Nullable;
import java.util.*;
import java.util.function.*;

/**
 * Server-thread portal extension points. Register ordinary Forge event listeners; Forge priority
 * orders listeners at each stage. Request IDs are the eventual pair IDs even for a cold target.
 * A request holds the exact stack and committed target until completion. Attach scopes during
 * Requested; scopes are entered for each synchronous piece of work and unwound in reverse order,
 * including exceptional exits. No scope is kept active while waiting for chunks.
 */
public final class PortalLifecycle {
    private PortalLifecycle() {}

    public static <E extends Event> E post(E event) {
        MinecraftForge.EVENT_BUS.post(event);
        return event;
    }

    public interface Scope extends AutoCloseable {
        void close();
    }
    public static class Scoped extends Event {
        private final List<Supplier<Scope>> scopes = new ArrayList<>();
        public void addScope(Supplier<Scope> enter) { scopes.add(Objects.requireNonNull(enter)); }
        public <T> T run(Supplier<T> action) { return run(0, action); }
        private <T> T run(int i, Supplier<T> action) {
            if (i == scopes.size()) return action.get();
            try (Scope scope = scopes.get(i).get()) { return run(i + 1, action); }
        }
    }

    public static final class Requested extends Scoped {
        public final UUID id = UUID.randomUUID();
        public final ServerPlayer player;
        public final ItemStack stack;
        public final PortalGunItem gun;
        public final InteractionHand hand;
        public final PortalGunData.Target selected;
        public final boolean emergency;
        public final PortalShotSettings settings;
        /** Owner's explicit favorite for this firing only. An emergency provider supplies its
         * own pinned UUID, a replacement route clears it. Never infer this from coordinates. */
        @Nullable public UUID waypoint;
        public PortalGunData.Target target;
        private boolean rejected;
        public Requested(ServerPlayer player, ItemStack stack, PortalGunItem gun,
                         PortalGunData.Target target, InteractionHand hand) {
            this(player, stack, gun, target, hand, false);
        }
        public Requested(ServerPlayer player, ItemStack stack, PortalGunItem gun,
                         PortalGunData.Target target, InteractionHand hand, boolean emergency) {
            this(player, stack, gun, target, hand, emergency,
                    PortalShotSettings.capture(player, gun.tier()));
        }
        public Requested(ServerPlayer player, ItemStack stack, PortalGunItem gun, PortalGunData.Target target,
                         InteractionHand hand, boolean emergency, PortalShotSettings settings) {
            this.settings = settings;
            this.player = player; this.stack = stack; this.gun = gun; this.hand = hand;
            this.selected = this.target = target;
            this.emergency = emergency;
        }
        public void reject() { rejected = true; }
        public boolean rejected() { return rejected; }
    }

    /** Server has accepted this rescue and sealed its old route. Extensions may now retire their
     * pending selection without disturbing an invalid key press or cancelling the new request. */
    public static final class EmergencyAccepted extends Event {
        public final Requested request;
        public EmergencyAccepted(Requested request) { this.request = request; }
    }

    public static final class InitialPlacement extends Event {
        public final Requested request;
        public PortalPlacementService.Placement source, destination;
        public InitialPlacement(Requested request, PortalPlacementService.Placement source,
                                PortalPlacementService.Placement destination) {
            this.request = request; this.source = source; this.destination = destination;
        }
    }
    /** Both levels are available. Corrections still undergo native world and interference checks. */
    public static final class PreparingDestination extends Event {
        public final Requested request;
        public final ServerLevel from, to;
        public final PortalPlacementService.Placement source;
        public final boolean resumed;
        public PortalPlacementService.Placement destination;
        public PortalGunData.Target target;
        private boolean rejected;
        public PreparingDestination(Requested request, ServerLevel from, ServerLevel to,
                PortalPlacementService.Placement source, PortalPlacementService.Placement destination, boolean resumed) {
            this.request = request; this.from = from; this.to = to; this.source = source;
            this.destination = destination; this.target = request.target; this.resumed = resumed;
        }
        public void reject() { rejected = true; }
        public boolean rejected() { return rejected; }
    }
    /** Target footprint tickets have succeeded; only Y or a ticket-preserving PortalPlacementService.atInnerWall adjustment is accepted before debit/history. */
    public static final class TicketedDestination extends Event {
        public final Requested request;
        public final PortalEntity portal;
        public PortalPlacementService.Placement placement;
        private boolean rejected;
        /** Rejection is final for this request. Both opening paths unwind tickets before debit/history. */
        public void reject() { rejected = true; }
        public boolean rejected() { return rejected; }
        public TicketedDestination(Requested request, PortalEntity portal) {
            this.request = request; this.portal = portal;
            this.placement = new PortalPlacementService.Placement(portal.position(), portal.normal());
        }
    }
    public static final class RecordingHistory extends Event {
        public final Requested request;
        public PortalHistoryEntry entry;
        public RecordingHistory(Requested request, PortalHistoryEntry entry) { this.request = request; this.entry = entry; }
    }
    public static final class Ready extends Event {
        public final Requested request;
        public final PortalEntity source, destination;
        public Ready(Requested request, PortalEntity source, PortalEntity destination) {
            this.request = request; this.source = source; this.destination = destination;
        }
    }
    public static final class Finished extends Event {
        public final Requested request;
        public final boolean opened;
        public Finished(Requested request, boolean opened) { this.request = request; this.opened = opened; }
    }
    /** Return a receipt from the one account that actually debits this shot. */
    public record Receipt(int energy, int fluid, Map<ResourceLocation,Integer> additional) {
        public Receipt { additional = Map.copyOf(additional); }
    }
    public enum ScreenBlock { READY, ACTION_COOLDOWN, UNAVAILABLE, NO_POWER, NO_FLUID, JAMMED }
    public interface Account {
        /** Read-only next-shot price for the held gun, including extension ammunition and modes. */
        default ScreenBlock screenBlock(ServerPlayer player, ItemStack gun) {
            if (availableFluid(gun) <= 0) return ScreenBlock.NO_FLUID;
            return availableEnergy(gun) < ((PortalGunItem)gun.getItem()).tier().defaultOpenEnergyCost()
                    ? ScreenBlock.NO_POWER : ScreenBlock.READY;
        }
        default boolean usesPortalPlacement(ItemStack gun) { return true; }
        /** Optional deployment feedback for an actual committed specialty pair. */
        default ResourceLocation deploymentIcon(Requested request, PortalEntity source) { return null; }
        int availableEnergy(ItemStack gun);
        int availableFluid(ItemStack gun);
        Receipt debit(Requested request);
    }
    public static final class SelectAccount extends Event {
        public final ItemStack stack;
        private Account account;
        public SelectAccount(ItemStack stack) { this.stack = stack; }
        /** First interested listener wins; ordinary guns keep the native account. */
        public void offer(Account value) { if (account == null) account = Objects.requireNonNull(value); }
        public Account account() { return account == null ? NATIVE_ACCOUNT : account; }
    }
    private static final Account NATIVE_ACCOUNT = new Account() {
        public int availableEnergy(ItemStack gun) { return PortalGunData.energy(gun); }
        public int availableFluid(ItemStack gun) { return PortalFluidBilling.availableWhole(gun); }
        public Receipt debit(Requested r) {
            int energy = PortalGunData.energy(r.stack);
            var fluid = Objects.requireNonNull(PortalFluidBilling.debitWhole(r.stack, 1), "Committed portal lost its fluid");
            PortalGunData.setEnergy(r.stack, energy - r.gun.tier().defaultOpenEnergyCost(), r.gun.tier());
            return new Receipt(energy - PortalGunData.energy(r.stack), fluid.ordinary(),
                    fluid.reserve() == 0 ? Map.of() : Map.of(new ResourceLocation("rick_technology", "reserve"), fluid.reserve()));
        }
    };
    public static Account account(ItemStack stack) { return post(new SelectAccount(stack)).account(); }
    public static final class Charged extends Event {
        public final Requested request;
        public final Receipt receipt;
        public Charged(Requested request, Receipt receipt) { this.request = request; this.receipt = receipt; }
    }
    public static final class Traversing extends Scoped {
        public final Entity traveller;
        public final PortalEntity source, destination;
        private boolean rejected;
        public Traversing(Entity traveller, PortalEntity source, PortalEntity destination) {
            this.traveller = traveller; this.source = source; this.destination = destination;
        }
        public void reject() { rejected = true; }
        public boolean rejected() { return rejected; }
    }
    public static final class Traversed extends Event {
        public final Entity traveller;
        public final PortalEntity source, destination;
        public Traversed(Entity traveller, PortalEntity source, PortalEntity destination) {
            this.traveller = traveller; this.source = source; this.destination = destination;
        }
    }
    public enum CloseReason { OWNER, REPLACED, EXPIRED, CANCELLED, INTERFERENCE, REMOVED, LEGACY_1_0_1_MIGRATION }
    /** Animation started. Scopes enter only on terminal severance. A cancelled hold never settles. */
    public static final class Closing extends Scoped {
        public final List<PortalEntity> endpoints;
        public final CloseReason reason;
        public final boolean fullyFormed;
        @Nullable public final LivingEntity closer;
        private final List<Runnable> settlementChecks = new ArrayList<>();
        private final List<java.util.function.BooleanSupplier> peekGuards = new ArrayList<>();
        public Closing(List<PortalEntity> endpoints, CloseReason reason, boolean fullyFormed, @Nullable LivingEntity closer) {
            this.endpoints = List.copyOf(endpoints); this.reason = reason; this.fullyFormed = fullyFormed; this.closer = closer;
        }
        /** Final authority checks run for all pairs settling that tick before any damage callback. */
        public void onSettlement(Runnable check) { settlementChecks.add(Objects.requireNonNull(check)); }
        public void prepareSettlement() { settlementChecks.forEach(Runnable::run); }
        /** An extension may protect an active peek during the reversible owner hold. Checked on the server thread. */
        public void protectPeeks(java.util.function.BooleanSupplier guard) { peekGuards.add(Objects.requireNonNull(guard)); }
        public boolean protectsPeeks() { return peekGuards.stream().anyMatch(java.util.function.BooleanSupplier::getAsBoolean); }
    }
    public static final class Closed extends Event {
        public final Closing close;
        public Closed(Closing close) { this.close = close; }
    }
}

