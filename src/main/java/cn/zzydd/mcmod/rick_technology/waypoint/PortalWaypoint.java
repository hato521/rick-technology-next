package cn.zzydd.mcmod.rick_technology.waypoint;

import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

public record PortalWaypoint(UUID id, String name, int x, int y, int z, ResourceLocation dimension,
                             boolean horizontal, int color, long createdAt) {
    public static final int MAX_NAME_LENGTH = 32;
    public static final int COLOR_COUNT = 16;
}
