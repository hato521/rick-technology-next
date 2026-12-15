package cn.zzydd.mcmod.rick_technology.advancement;

import cn.zzydd.mcmod.rick_technology.Diagnostics;

import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import net.minecraft.advancements.Advancement;
import net.minecraft.advancements.AdvancementProgress;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

public final class ModAdvancements {
    public static final String POWER_OF_AETHER = "power_of_aether";
    public static final String POWER_OF_SPACE = "power_of_space";
    public static final String TELEPORTATION_BASICS = "teleportation_basics";
    public static final String MASTER_SPACE = "master_space";
    public static final String SPACE_TELEPORTATION = "space_teleportation";
    public static final String MASTER_DIMENSIONS = "master_dimensions";
    public static final String INTERDIMENSIONAL_TELEPORTATION = "interdimensional_teleportation";
    public static final String CENTRAL_FINITE_CURVE = "central_finite_curve";
    public static final String SEASON_5_EPISODE_10 = "season_5_episode_10";
    public static final String FOOLS_RUSH_IN = "fools_rush_in";
    public static final String SEASON_9_EPISODE_6 = "season_9_episode_6";
    public static final String TERMINAL_VELOCITY = "terminal_velocity";
    public static final String BREAK_FINITE_CURVE = "break_finite_curve";
    public static final String AETHER_ENERGY = "aether_energy";
    public static final String SUB_AETHER_INTERFERENCE = "sub_aether_interference";
    public static final String SUPER_AETHER_INTERFERENCE = "super_aether_interference";

    public static void grant(ServerPlayer player, String path) {
        ResourceLocation id = RickPortalTechnology.id(path);
        Advancement advancement = player.server.getAdvancements().getAdvancement(id);
        if (advancement == null) {
            Diagnostics.warn("Cannot grant missing advancement {}", id);
            return;
        }
        AdvancementProgress progress = player.getAdvancements().getOrStartProgress(advancement);
        for (String criterion : progress.getRemainingCriteria()) {
            player.getAdvancements().award(advancement, criterion);
        }
    }

    private ModAdvancements() {
    }
}
