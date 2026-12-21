package cn.zzydd.mcmod.rick_technology.waypoint;

import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

public record PortalWaypoint(UUID id, String name, int x, int y, int z, ResourceLocation dimension,
                             boolean horizontal, int color, long createdAt, Origin origin) {
    /** 只标注从本人哪条历史的哪一端建立。它不是位置键，也不参与世界保留。 */
    public record Origin(UUID history, boolean destination) {}

    // 沿用普通创建、扩展轮盘及旧调用方的构造入口。
    public PortalWaypoint(UUID id, String name, int x, int y, int z, ResourceLocation dimension,
                          boolean horizontal, int color, long createdAt) {
        this(id,name,x,y,z,dimension,horizontal,color,createdAt,null);
    }

    public boolean matches(cn.zzydd.mcmod.rick_technology.history.PortalHistoryEntry.Endpoint end) {
        return x==end.x() && y==end.y() && z==end.z()
                && dimension.equals(end.dimension()) && horizontal==end.horizontal();
    }

    public static final int MAX_NAME_LENGTH = 32;
    public static final int COLOR_COUNT = 16;
}
