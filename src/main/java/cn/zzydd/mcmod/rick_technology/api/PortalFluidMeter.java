package cn.zzydd.mcmod.rick_technology.api;

/**
 * Prepaid change from whole-use reservoirs. A unit is one ten-thousandth of a use.
 * Sub-unit change survives a series of charges whose period does not divide 10,000.
 * Callers can inspect or simulate a meter without modifying an item.
 */
public final class PortalFluidMeter {
    public static final long UNIT = 10_000;
    private static final double EPSILON = 1e-8;
    private static final long MAX_COST = ((long) Integer.MAX_VALUE + 1) * UNIT - 1;
    private long remainder;
    private double fractionalUnit;

    public PortalFluidMeter(long units) { this(units, 0); }

    public PortalFluidMeter(long units, double subunit) {
        remainder = Math.max(0, Math.min(UNIT - 1, units));
        fractionalUnit = Double.isFinite(subunit) && subunit >= 0 && subunit < 1 ? subunit : 0;
    }

    public long remainder() { return remainder; }
    public double fractionalUnit() { return fractionalUnit; }

    public boolean canPay(int stock, long units) {
        return units >= 0 && units <= Math.max(0, (long) stock) * UNIT + remainder;
    }

    public boolean canPayUses(int stock, double uses) {
        double units = uses * UNIT;
        return valid(units) && canPay(stock, adjustedUnits(units));
    }

    public int advance(long units) {
        if (!canPay(Integer.MAX_VALUE, units)) throw new IllegalArgumentException("Fluid cost outside whole stock range");
        long unpaid = Math.max(0, units - remainder);
        int debit = (int) ((unpaid + UNIT - 1) / UNIT);
        remainder += debit * UNIT - units;
        return debit;
    }

    public int advanceUses(double uses) {
        double units = uses * UNIT;
        if (!valid(units)) throw new IllegalArgumentException("Invalid fluid cost: " + uses);
        long adjusted = adjustedUnits(units);
        int debit = advance(adjusted);
        // Isolate the fractional subtraction from the large whole-stock product. This preserves
        // a small prepaid change even when the same charge removes many whole uses.
        double change = fractionalUnit - (units - (long) units) + (adjusted - (long) units);
        fractionalUnit = change < EPSILON ? 0 : change;
        return debit;
    }

    /** Add positive uses and normalize their prepaid fraction; return whole uses to store. */
    int credit(double uses) {
        long whole = (long) uses;
        double units = (uses - whole) * UNIT;
        long integral = (long) units;
        double sub = fractionalUnit + (units - integral);
        if (sub >= 1 - EPSILON) { integral++; sub = Math.max(0, sub - 1); }
        fractionalUnit = sub;
        remainder += integral;
        whole += remainder / UNIT;
        remainder %= UNIT;
        return Math.toIntExact(whole);
    }

    private long adjustedUnits(double units) {
        long integer = (long) units;
        double fraction = fractionalUnit - (units - integer);
        if (fraction < -EPSILON) return integer + 1;
        return integer;
    }

    private static boolean valid(double units) {
        return Double.isFinite(units) && units >= 0 && units < MAX_COST + 1d;
    }
}
