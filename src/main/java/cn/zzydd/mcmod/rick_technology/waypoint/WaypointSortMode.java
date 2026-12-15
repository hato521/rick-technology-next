package cn.zzydd.mcmod.rick_technology.waypoint;

public enum WaypointSortMode {
    CUSTOM,
    NAME,
    TIME;

    public java.util.List<PortalWaypoint> order(java.util.List<PortalWaypoint> entries, boolean descending) {
        if (this == CUSTOM) return java.util.List.copyOf(entries);
        java.util.Comparator<PortalWaypoint> order = this == TIME
                ? java.util.Comparator.comparingLong(PortalWaypoint::createdAt)
                : java.util.Comparator.comparing(PortalWaypoint::name, String.CASE_INSENSITIVE_ORDER);
        return entries.stream().sorted(descending ? order.reversed() : order).toList();
    }

    public static WaypointSortMode byId(int id) {
        return values()[Math.max(0, Math.min(id, values().length - 1))];
    }
}
