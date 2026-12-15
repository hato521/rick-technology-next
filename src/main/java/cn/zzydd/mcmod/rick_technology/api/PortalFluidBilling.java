package cn.zzydd.mcmod.rick_technology.api;

import cn.zzydd.mcmod.rick_technology.Diagnostics;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem;
import cn.zzydd.mcmod.rick_technology.util.NbtKeys;
import com.google.common.collect.MapMaker;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.Objects;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Exact fluid accounting for extensions on the logical server. Each begin acquires one lease
 * on the physical gun; finish it on release, cancellation or failure. Overlapping features
 * share one meter. Prices and reserve eligibility belong to the extension. This class owns
 * preflight, whole debits, fractional change, snapshots and settlement.
 */
public final class PortalFluidBilling {
    public static final String CREDIT = "rick_technology:fluid_credit";
    public static final String UNITS = "units";
    public static final String SUBUNIT = "subunit";

    /** Register at common setup; the first provider that supports this gun supplies its reserve.
     * read/write address the raw item storage (write also receives detached save copies).
     * usable returns the portion currently eligible to spend; it must never mutate the stack.
     */
    public interface Reserve {
        boolean supports(ItemStack gun);
        int read(ItemStack gun);
        int usable(ItemStack gun, int stored);
        void write(ItemStack gun, int amount);
    }

    private static final CopyOnWriteArrayList<Reserve> RESERVES = new CopyOnWriteArrayList<>();
    // Weak identity keys: equal NBT or the same persistent gun UUID cannot borrow another
    // stack's live session. Values never hold their key, even with multiple lease owners.
    private static final ConcurrentMap<ItemStack, Account> ACTIVE = new MapMaker().weakKeys().makeMap();

    /** Active consumers may contribute their own pending charge to a durable snapshot.
     * Return the supplied snapshot unchanged or write into a detached copy; never change the live gun. */
    public interface SnapshotContributor {
        ItemStack snapshot(ItemStack gun, ItemStack current);
    }
    private static final CopyOnWriteArrayList<SnapshotContributor> SNAPSHOTS = new CopyOnWriteArrayList<>();
    public static void registerSnapshotContributor(SnapshotContributor contributor) {
        SNAPSHOTS.add(Objects.requireNonNull(contributor));
    }

    public static final class Account {
        private final PortalFluidMeter meter;
        private final Reserve reserve;
        private int ordinary;
        private int extra;
        private int leases = 1;
        private boolean dirty;
        java.lang.ref.WeakReference<net.minecraft.world.entity.LivingEntity> viewer;
        int displaySlot=-1,displayTier,displayOrdinary;

        private Account(ItemStack gun) {
            ordinary = PortalGunData.fluid(gun);
            reserve = reserveFor(gun);
            extra = reserve == null ? 0 : Math.max(0, reserve.read(gun));
            meter = readCredit(gun);
            dirty = hasLegacyCredit(gun);
        }

        public int ordinaryFluid() { return ordinary; }
        public void setOrdinaryFluid(int amount) {
            if (ordinary != amount) { ordinary = amount; dirty = true; }
        }

        /** A snapshot. Changes to a snapshot never affect the live balance. */
        public PortalFluidMeter meter() { return new PortalFluidMeter(meter.remainder(), meter.fractionalUnit()); }

        private int usableReserve(ItemStack gun) { return eligible(reserve, gun, extra); }
    }

    public static void registerReserve(Reserve reserve) { RESERVES.add(Objects.requireNonNull(reserve)); }

    @Nullable public static Account account(ItemStack gun) { return ACTIVE.get(gun); }

    public static Account begin(ItemStack gun) {
        if (!(gun.getItem() instanceof PortalGunItem)) throw new IllegalArgumentException("Expected a portal gun");
        Account active = account(gun);
        if (active == null) {
            active = new Account(gun);
            ACTIVE.put(gun, active);
        } else {
            active.leases++;
        }
        return active;
    }

    public static Account begin(ItemStack gun,net.minecraft.world.entity.LivingEntity holder,int slot){
        Account active=begin(gun);GunFluidView.observe(active,holder,gun,slot);return active;
    }

    public static PortalFluidMeter meter(ItemStack gun) {
        Account active = account(gun);
        return active == null ? readCredit(gun) : active.meter();
    }

    public static long wholeUses(double rate) {
        double units = rate * PortalFluidMeter.UNIT;
        if (!Double.isFinite(units) || units < 0 || units >= Long.MAX_VALUE)
            throw new IllegalArgumentException("Invalid fluid rate: " + rate);
        return Math.round(units);
    }

    public static boolean canPayUnits(ItemStack gun, long units) {
        var active = account(gun);
        return (active == null ? readCredit(gun) : active.meter).canPay(available(gun, active), units);
    }

    public static boolean canPay(ItemStack gun, double uses) {
        var active = account(gun);
        return (active == null ? readCredit(gun) : active.meter).canPayUses(available(gun, active), uses);
    }

    /** Amounts actually removed by an integral tariff. Fractional change is never tender for these charges. */
    public record WholeDebit(int ordinary, int reserve) {}

    public static int availableWhole(ItemStack gun) { return available(gun, account(gun)); }

    /** On the game thread, charge whole uses without opening a fractional session.
     * A shortfall leaves both reservoirs untouched. The receipt can be attached to a portal pair. */
    @Nullable public static WholeDebit debitWhole(ItemStack gun, int uses) {
        if (uses < 0 || !(gun.getItem() instanceof PortalGunItem item)) return null;
        Account active = account(gun);
        Reserve reserve = active == null ? reserveFor(gun) : active.reserve;
        int stored = active != null ? active.extra : reserve == null ? 0 : Math.max(0, reserve.read(gun));
        int ordinary = PortalGunData.fluid(gun);
        int fromReserve = Math.min(uses, eligible(reserve, gun, stored));
        int fromOrdinary = uses - fromReserve;
        if (ordinary < fromOrdinary) return null;
        if (fromReserve > 0) {
            if (active == null) reserve.write(gun, stored - fromReserve);
            else { active.extra -= fromReserve; active.dirty = true; }
        }
        if (fromOrdinary > 0) PortalGunData.setFluid(gun, ordinary - fromOrdinary, item.tier());
        return new WholeDebit(fromOrdinary, fromReserve);
    }

    /** Preflight and debit are one server-thread operation. Rejection leaves both reservoirs and credit intact. */
    public static boolean pay(ItemStack gun, double uses) {
        Account active = requireLease(gun);
        int extra = active.usableReserve(gun);
        if (!active.meter.canPayUses(total(active.ordinary, extra), uses)) return false;
        if (uses != 0) debit(gun, active, active.meter.advanceUses(uses), extra);
        return true;
    }

    /** Return the number of whole uses actually removed, including zero for prepaid change, or -1 on refusal. */
    public static int payUnits(ItemStack gun, long units) {
        Account active = requireLease(gun);
        int extra = active.usableReserve(gun);
        if (!active.meter.canPay(total(active.ordinary, extra), units)) return -1;
        if (units == 0) return 0;
        int cost = active.meter.advance(units);
        debit(gun, active, cost, extra);
        return cost;
    }

    private static void debit(ItemStack gun, Account active, int cost, int eligibleReserve) {
        int reserveDebit = Math.min(cost, eligibleReserve);
        active.extra -= reserveDebit;
        active.dirty = true;
        if (cost > reserveDebit) {
            // Keep ordinary balance observers (e.g. scheduled refill) on the same native write path.
            PortalGunData.setFluid(gun, active.ordinary - (cost - reserveDebit), ((PortalGunItem) gun.getItem()).tier());
        }
    }

    /** Deposit into ordinary stock and prepaid change on the server. Nested leases share
     * the same meter as ongoing weapon and phase charges. Return the amount that fit. */
    public static double credit(ItemStack gun, double uses) {
        if (!(gun.getItem() instanceof PortalGunItem item) || !Double.isFinite(uses) || uses <= 0) return 0;
        Account active = begin(gun);
        try {
            int space = item.tier().defaultFuelCapacity() - active.ordinary;
            if (space <= 0) return 0;
            double change = (active.meter.remainder() + active.meter.fractionalUnit()) / PortalFluidMeter.UNIT;
            double accepted = Math.min(uses, space - change);
            if (accepted <= 0) return 0;
            int whole = active.meter.credit(accepted);
            if (whole > 0) PortalGunData.setFluid(gun, active.ordinary + whole, item.tier());
            active.dirty = true;
            return accepted;
        } finally {
            finish(gun);
        }
    }

    private static int available(ItemStack gun, @Nullable Account active) {
        if (active != null) return total(active.ordinary, active.usableReserve(gun));
        Reserve reserve = reserveFor(gun);
        int stored = reserve == null ? 0 : Math.max(0, reserve.read(gun));
        return total(PortalGunData.fluid(gun), eligible(reserve, gun, stored));
    }

    private static int total(int ordinary, int extra) {
        return (int) Math.min(Integer.MAX_VALUE, Math.max(0L, ordinary) + extra);
    }

    private static int eligible(@Nullable Reserve reserve, ItemStack gun, int stored) {
        return reserve == null ? 0 : Math.max(0, Math.min(stored, reserve.usable(gun, stored)));
    }

    private static Account requireLease(ItemStack gun) {
        var active = account(gun);
        if (active == null) throw new IllegalStateException("Decimal payment requires an active bill");
        return active;
    }

    private static Reserve reserveFor(ItemStack gun) {
        for (var reserve : RESERVES) if (reserve.supports(gun)) return reserve;
        return null;
    }

    public static int storedReserve(ItemStack gun, int persisted) {
        var active = account(gun);
        return active == null || active.reserve == null ? persisted : active.extra;
    }

    public static boolean setReserveIfActive(ItemStack gun, int amount) {
        var active = account(gun);
        if (active == null || active.reserve == null) return false;
        int stock = Math.max(0, amount);
        if (active.extra != stock) { active.extra = stock; active.dirty = true; }
        return true;
    }

    public static void checkpoint(ItemStack gun) {
        var active = account(gun);
        if (active == null || !active.dirty) return;
        boolean migrated = hasLegacyCredit(gun);
        writeSnapshot(gun, active);
        active.dirty = false;
        if (migrated) Diagnostics.info("【迁移】 LEGACY_ADDON_FUEL_MIGRATION item={} creditUnits={} subunit={}",
                gun.getItem(), active.meter.remainder(), active.meter.fractionalUnit());
    }

    public static void finish(ItemStack gun) {
        var active = account(gun);
        if (active == null) return;
        if (active.leases > 1) { active.leases--; return; }
        checkpoint(gun);
        ACTIVE.remove(gun, active);
    }

    /** Preserve an already-detached extension snapshot. Native inventory synchronization copies
     * do not attach the live account or change the held stack's NBT. */
    public static ItemStack forSave(ItemStack gun, ItemStack snapshot) {
        var active = account(gun);
        if (snapshot.isEmpty()) return snapshot;
        if (active == null) {
            // 【迁移】 LEGACY_ADDON_FUEL_MIGRATION: simply resaving an old gun must carry its
            // change forward, even if no consumer ever opens an account in this session.
            if (!(gun.getItem() instanceof PortalGunItem) || !hasLegacyCredit(gun)) return snapshot;
            ItemStack detached = snapshot == gun ? gun.copy() : snapshot;
            writeCredit(detached, readCredit(gun));
            removeLegacyCredit(detached);
            return detached;
        }
        for (var contributor : SNAPSHOTS) snapshot=contributor.snapshot(gun,snapshot);
        if (!active.dirty) return snapshot;
        ItemStack copy = snapshot == gun ? gun.copy() : snapshot;
        writeSnapshot(copy, active);
        return copy;
    }

    private static void writeSnapshot(ItemStack target, Account active) {
        target.getOrCreateTag().putInt(NbtKeys.GUN_PORTAL_FLUID, active.ordinary);
        if (active.reserve != null) active.reserve.write(target, active.extra);
        writeCredit(target, active.meter);
        removeLegacyCredit(target);
    }

    private static void writeCredit(ItemStack target, PortalFluidMeter meter) {
        long units = meter.remainder();
        double subunit = meter.fractionalUnit();
        if (units == 0 && subunit == 0) {
            target.removeTagKey(CREDIT);
        } else {
            CompoundTag credit = target.getOrCreateTagElement(CREDIT);
            credit.putLong(UNITS, units);
            if (subunit == 0) credit.remove(SUBUNIT);
            else credit.putDouble(SUBUNIT, subunit);
        }
    }

    private static PortalFluidMeter readCredit(ItemStack gun) {
        var canonical = gun.getTagElement(CREDIT);
        if (canonical != null) return new PortalFluidMeter(canonical.getLong(UNITS), canonical.getDouble(SUBUNIT));
        return readLegacyCredit(gun);
    }

    // 【迁移】 LEGACY_ADDON_FUEL_MIGRATION: the canonical compound wins even when empty.
    // Only these two former credit fields move. Module slots, reserve, heat and older unrelated
    // tags remain extension-owned. This entire old-key block can retire after the upgrade window.
    private static final String LEGACY_MODULES = "rick_technology_addon:upgrades";
    private static final String LEGACY_UNITS = "fluidCreditUnits";
    private static final String LEGACY_SUBUNIT = "fluidCreditSubunit";

    private static PortalFluidMeter readLegacyCredit(ItemStack gun) {
        var legacy = gun.getTagElement(LEGACY_MODULES);
        return legacy == null ? new PortalFluidMeter(0) :
                new PortalFluidMeter(legacy.getLong(LEGACY_UNITS), legacy.getDouble(LEGACY_SUBUNIT));
    }

    private static boolean hasLegacyCredit(ItemStack gun) {
        var legacy = gun.getTagElement(LEGACY_MODULES);
        return legacy != null && (legacy.contains(LEGACY_UNITS) || legacy.contains(LEGACY_SUBUNIT));
    }

    private static void removeLegacyCredit(ItemStack gun) {
        var legacy = gun.getTagElement(LEGACY_MODULES);
        if (legacy == null) return;
        legacy.remove(LEGACY_UNITS);
        legacy.remove(LEGACY_SUBUNIT);
    }

    private PortalFluidBilling() {}
}
