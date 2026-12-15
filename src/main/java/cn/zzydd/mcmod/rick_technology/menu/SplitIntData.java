package cn.zzydd.mcmod.rick_technology.menu;

import net.minecraft.world.inventory.DataSlot;

import java.util.function.IntSupplier;

/**
 * Synchronizes a non-negative 32-bit menu value through two vanilla 16-bit DataSlots.
 */
public final class SplitIntData {
    private final IntSupplier serverValue;
    private int clientLow;
    private int clientHigh;

    private final DataSlot lowSlot = new DataSlot() {
        @Override
        public int get() {
            return serverValue == null ? clientLow : serverValue.getAsInt() & 0xFFFF;
        }

        @Override
        public void set(int value) {
            clientLow = value & 0xFFFF;
        }
    };

    private final DataSlot highSlot = new DataSlot() {
        @Override
        public int get() {
            return serverValue == null ? clientHigh : serverValue.getAsInt() >>> 16 & 0xFFFF;
        }

        @Override
        public void set(int value) {
            clientHigh = value & 0xFFFF;
        }
    };

    private SplitIntData(IntSupplier serverValue, int initialValue) {
        this.serverValue = serverValue;
        clientLow = initialValue & 0xFFFF;
        clientHigh = initialValue >>> 16 & 0xFFFF;
    }

    public static SplitIntData server(IntSupplier value) {
        return new SplitIntData(value, 0);
    }

    public static SplitIntData client(int initialValue) {
        return new SplitIntData(null, initialValue);
    }

    public DataSlot lowSlot() {
        return lowSlot;
    }

    public DataSlot highSlot() {
        return highSlot;
    }

    public int get() {
        return serverValue == null
                ? clientHigh << 16 | clientLow
                : serverValue.getAsInt();
    }
}
