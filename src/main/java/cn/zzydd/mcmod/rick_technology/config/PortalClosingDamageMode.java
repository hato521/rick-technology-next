package cn.zzydd.mcmod.rick_technology.config;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.GameType;
import net.minecraft.server.level.ServerPlayer;

public enum PortalClosingDamageMode {
    OFF,
    NORMAL,
    MAX;

    public boolean canSever(LivingEntity entity) {
        return switch (this) {
            case OFF -> false;
            case NORMAL -> !(entity instanceof ServerPlayer player)
                    || player.gameMode.getGameModeForPlayer() == GameType.SURVIVAL;
            case MAX -> true;
        };
    }
}
