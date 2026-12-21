package cn.zzydd.mcmod.rick_technology.waypoint;

import cn.zzydd.mcmod.rick_technology.config.ServerConfig;
import cn.zzydd.mcmod.rick_technology.api.PortalReferencesChanged;
import cn.zzydd.mcmod.rick_technology.snapshot.SnapshotServer;
import cn.zzydd.mcmod.rick_technology.menu.PortalGunMenu;
import net.minecraftforge.common.MinecraftForge;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

public final class PortalWaypointStore {
    private static final String ROOT_KEY = "rick_technology:portal_waypoints";
    private static final String ENTRIES_KEY = "entries";
    private static final String SORT_MODE_KEY = "sort_mode";
    private static final String SORT_DESCENDING_KEY = "sort_descending";

    public static List<PortalWaypoint> get(ServerPlayer player) {
        List<PortalWaypoint> result = new ArrayList<>();
        CompoundTag data = player.getPersistentData().getCompound(ROOT_KEY);
        ListTag entries = data.getList(ENTRIES_KEY, Tag.TAG_COMPOUND);
        for (int i = 0; i < entries.size(); i++) {
            CompoundTag entry = entries.getCompound(i);
            ResourceLocation dimension = ResourceLocation.tryParse(entry.getString("dimension"));
            if (!entry.hasUUID("id") || dimension == null) continue;
            result.add(new PortalWaypoint(entry.getUUID("id"), entry.getString("name"),
                    entry.getInt("x"), entry.getInt("y"), entry.getInt("z"), dimension,
                    entry.getBoolean("horizontal"), Math.max(0, Math.min(entry.getInt("color"), 15)),
                    entry.getLong("created_at"), entry.hasUUID("history")
                            ? new PortalWaypoint.Origin(entry.getUUID("history"),entry.getBoolean("destination")) : null));
        }
        return result;
    }

    public static boolean create(ServerPlayer player, String name, int x, int y, int z,
                                 ResourceLocation dimension, boolean horizontal, int color) {
        return create(player,name,x,y,z,dimension,horizontal,color,null);
    }
    public static boolean create(ServerPlayer player, String name, int x, int y, int z,
                                 ResourceLocation dimension, boolean horizontal, int color,UUID capture) {
        List<PortalWaypoint> entries = get(player);
        if (entries.size() >= ServerConfig.maxWaypointsPerPlayer() || !validName(name)) return false;
        // New waypoints are inserted at the top of the custom order.
        UUID id=UUID.randomUUID();
        var point = new PortalWaypoint(id, name.trim(), x, y, z, dimension,
                horizontal, Math.max(0, Math.min(color, 15)), System.currentTimeMillis());
        if (player.containerMenu instanceof PortalGunMenu menu) point = menu.bookmarks.withOrigin(point);
        entries.add(0, point);
        save(player, entries);
        SnapshotServer.local(player,id,capture);
        return true;
    }

    public static boolean update(ServerPlayer player, UUID id, String name, int x, int y, int z,
                                 ResourceLocation dimension, boolean horizontal, int color) {
        return update(player,id,name,x,y,z,dimension,horizontal,color,null);
    }
    public static boolean update(ServerPlayer player, UUID id, String name, int x, int y, int z,
                                 ResourceLocation dimension, boolean horizontal, int color,UUID capture) {
        if (!validName(name)) return false;
        List<PortalWaypoint> entries = get(player);
        for (int i = 0; i < entries.size(); i++) {
            PortalWaypoint old = entries.get(i);
            if (!old.id().equals(id)) continue;
            boolean moved = old.x()!=x || old.y()!=y || old.z()!=z
                    || !old.dimension().equals(dimension) || old.horizontal()!=horizontal;
            entries.set(i, new PortalWaypoint(old.id(), name.trim(), x, y, z, dimension,
                    horizontal, Math.max(0, Math.min(color, 15)), old.createdAt(), moved ? null : old.origin()));
            save(player, entries);
            if(moved){
                PlayerPortalTarget.detach(player,id);
                SnapshotServer.resetPoint(player,id,false);
                SnapshotServer.local(player,id,capture);
            }
            return true;
        }
        return false;
    }

    public static boolean delete(ServerPlayer player, UUID id) {
        List<PortalWaypoint> entries = get(player);
        if (!entries.removeIf(entry -> entry.id().equals(id))) return false;
        save(player, entries);
        PlayerPortalTarget.detach(player,id);
        SnapshotServer.resetPoint(player,id,true);
        return true;
    }

    public static boolean move(ServerPlayer player, UUID id, int direction) {
        if (direction != -1 && direction != 1) return false;
        List<PortalWaypoint> entries = get(player);
        int index = -1;
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).id().equals(id)) {
                index = i;
                break;
            }
        }
        int target = index + direction;
        if (index < 0 || target < 0 || target >= entries.size()) return false;
        PortalWaypoint moved = entries.remove(index);
        entries.add(target, moved);
        save(player, entries);
        return true;
    }

    /** A drag is one edit relative to a stable anchor. A vanished anchor cancels the drop. */
    public static boolean place(ServerPlayer player, UUID id, UUID before) {
        var entries = get(player);
        if (!place(entries, id, before)) return false;
        save(player, entries);
        return true;
    }

    public static boolean place(List<PortalWaypoint> entries, UUID id, UUID before) {
        int from = -1, to = before == null ? entries.size() : -1;
        for (int i = 0; i < entries.size(); i++) {
            UUID key = entries.get(i).id();
            if (key.equals(id)) from = i;
            if (key.equals(before)) to = i;
        }
        if (from < 0 || to < 0 || from == to || from + 1 == to) return false;
        PortalWaypoint moved = entries.remove(from);
        entries.add(to > from ? to - 1 : to, moved);
        return true;
    }

    public static WaypointSortMode sortMode(ServerPlayer player) {
        CompoundTag data = player.getPersistentData().getCompound(ROOT_KEY);
        return data.contains(SORT_MODE_KEY, Tag.TAG_INT)
                ? WaypointSortMode.byId(data.getInt(SORT_MODE_KEY))
                : WaypointSortMode.TIME;
    }

    public static boolean sortDescending(ServerPlayer player) {
        CompoundTag data = player.getPersistentData().getCompound(ROOT_KEY);
        return !data.contains(SORT_DESCENDING_KEY, Tag.TAG_BYTE) || data.getBoolean(SORT_DESCENDING_KEY);
    }

    public static void setSort(ServerPlayer player, WaypointSortMode mode, boolean descending) {
        CompoundTag data = player.getPersistentData().getCompound(ROOT_KEY).copy();
        data.putInt(SORT_MODE_KEY, mode.ordinal());
        data.putBoolean(SORT_DESCENDING_KEY, descending);
        player.getPersistentData().put(ROOT_KEY, data);
    }

    public static void copy(ServerPlayer from, ServerPlayer to) {
        if (from.getPersistentData().contains(ROOT_KEY, Tag.TAG_COMPOUND)) {
            to.getPersistentData().put(ROOT_KEY, from.getPersistentData().getCompound(ROOT_KEY).copy());
        }
    }

    private static boolean validName(String name) {
        // The stored name is trimmed; validate the trimmed length so surrounding
        // spaces are not counted against the limit.
        return name != null && !name.trim().isEmpty() && name.trim().length() <= PortalWaypoint.MAX_NAME_LENGTH;
    }

    /** Accepts live or detached player ForgeData. Retain readable dimension references even in
     * partial old entries whose missing UUID would exclude them from the player's menu. */
    public static void forEachDimension(CompoundTag playerData, Consumer<String> dimensions) {
        ListTag entries = playerData.getCompound(ROOT_KEY).getList(ENTRIES_KEY, Tag.TAG_COMPOUND);
        for (Tag entry : entries) dimensions.accept(((CompoundTag) entry).getString("dimension"));
    }

    private static void save(ServerPlayer player, List<PortalWaypoint> entries) {
        CompoundTag data = player.getPersistentData().getCompound(ROOT_KEY).copy();
        ListTag list = new ListTag();
        for (PortalWaypoint entry : entries) {
            CompoundTag tag = new CompoundTag();
            tag.putUUID("id", entry.id());
            tag.putString("name", entry.name());
            tag.putInt("x", entry.x());
            tag.putInt("y", entry.y());
            tag.putInt("z", entry.z());
            tag.putString("dimension", entry.dimension().toString());
            tag.putBoolean("horizontal", entry.horizontal());
            tag.putInt("color", entry.color());
            tag.putLong("created_at", entry.createdAt());
            if (entry.origin() != null) {
                tag.putUUID("history",entry.origin().history());
                tag.putBoolean("destination",entry.origin().destination());
            }
            list.add(tag);
        }
        data.put(ENTRIES_KEY, list);
        player.getPersistentData().put(ROOT_KEY, data);
        MinecraftForge.EVENT_BUS.post(new PortalReferencesChanged(player));
    }

    private PortalWaypointStore() {
    }
}
