package cn.zzydd.mcmod.rick_technology.waypoint;

import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Only affects importing notes. Existing points may legally have the same name. */
public final class NoteNames {
    public record Choice(String name, boolean existing) {}

    public static Choice choose(List<PortalWaypoint> points, String name, PortalGunData.Target target, int color) {
        Set<String> taken = new HashSet<>(), matching = new HashSet<>();
        for (var point : points) {
            taken.add(point.name());
            if (point.color() == color && point.dimension().equals(target.dimension())
                    && point.x() == target.x() && point.y() == target.y() && point.z() == target.z()
                    && point.horizontal() == target.horizontal()) matching.add(point.name());
        }
        // 即使后来删除了原占名点，也能找到上次避让后存下的副本。不同留言可指向同一地点。
        if (matching.contains(name)) return new Choice(name,true);
        String free = taken.contains(name) ? null : name;
        if (!matching.isEmpty() || free == null) {
            for (int n = 2; n <= points.size() + 1; n++) {
                String candidate = numbered(name,n);
                if (matching.contains(candidate)) return new Choice(candidate,true);
                if (free == null && !taken.contains(candidate)) free = candidate;
                if (matching.isEmpty() && free != null) break;
            }
        }
        return new Choice(free,false);
    }

    private static String numbered(String value,int n) {
        String suffix = " (" + n + ")";
        int end = Math.min(value.length(),PortalWaypoint.MAX_NAME_LENGTH - suffix.length());
        if (end > 0 && Character.isHighSurrogate(value.charAt(end - 1))) --end;
        return value.substring(0,end).stripTrailing() + suffix;
    }

    private NoteNames() {}
}
