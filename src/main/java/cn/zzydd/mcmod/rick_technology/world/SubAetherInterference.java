package cn.zzydd.mcmod.rick_technology.world;

import cn.zzydd.mcmod.rick_technology.block.entity.EmitterTier;
import cn.zzydd.mcmod.rick_technology.block.entity.SubAetherEmitterBlockEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class SubAetherInterference {
    private static final Set<SubAetherEmitterBlockEntity> LOADED = ConcurrentHashMap.newKeySet();

    public enum Strength {
        NONE, SUB_AETHER, SUPER_AETHER;

        public boolean blocks(boolean gunBypassesSubAether) {
            return this == SUPER_AETHER || this == SUB_AETHER && !gunBypassesSubAether;
        }
    }

    public static void register(SubAetherEmitterBlockEntity emitter) { LOADED.add(emitter); }
    public static void unregister(SubAetherEmitterBlockEntity emitter) { LOADED.remove(emitter); }
    public static void clearServer(MinecraftServer server) {
        LOADED.removeIf(emitter -> emitter.getLevel() instanceof ServerLevel level
                && level.getServer() == server);
    }

    public static Strength strengthAt(ServerLevel level, double x, double y, double z) {
        LOADED.removeIf(blockEntity -> blockEntity.isRemoved() || blockEntity.getLevel() == null);
        Strength result = Strength.NONE;
        for (SubAetherEmitterBlockEntity emitter : LOADED) {
            Level emitterLevel = emitter.getLevel();
            if (emitterLevel != level || !emitter.active()) continue;
            double radius = emitter.radius();
            if (emitter.getBlockPos().getCenter().distanceToSqr(x, y, z) > radius * radius) continue;
            if (emitter.tier() == EmitterTier.SUPER_AETHER) return Strength.SUPER_AETHER;
            result = Strength.SUB_AETHER;
        }
        return result;
    }

    public static boolean blocks(ServerLevel level, double x, double y, double z, boolean gunBypassesSubAether) {
        return strengthAt(level, x, y, z).blocks(gunBypassesSubAether);
    }

    private SubAetherInterference() {
    }
}
