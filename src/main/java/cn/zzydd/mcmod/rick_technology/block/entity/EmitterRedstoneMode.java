package cn.zzydd.mcmod.rick_technology.block.entity;

import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.core.BlockPos;

public enum EmitterRedstoneMode {
    IGNORED,
    HIGH,
    LOW;

    public boolean allowsOperation(Level level, BlockPos pos) {
        boolean powered = level.hasNeighborSignal(pos);
        return switch (this) {
            case IGNORED -> true;
            case HIGH -> powered;
            case LOW -> !powered;
        };
    }

    public EmitterRedstoneMode next() {
        return values()[(ordinal() + 1) % values().length];
    }

    public static EmitterRedstoneMode byId(int id) {
        return values()[Mth.clamp(id, 0, values().length - 1)];
    }
}
