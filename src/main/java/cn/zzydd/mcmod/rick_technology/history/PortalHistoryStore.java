package cn.zzydd.mcmod.rick_technology.history;

import cn.zzydd.mcmod.rick_technology.portal.PortalStyle;
import cn.zzydd.mcmod.rick_technology.api.PortalReferencesChanged;
import cn.zzydd.mcmod.rick_technology.snapshot.SnapshotServer;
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

/**
 * Per-player, per-server/save portal history stored in the player persistent
 * data compound. Forge 1.20.1 has no attachment system; the 1.21.1 build used
 * the same NBT-backed player data, so this class ports almost verbatim.
 */
public final class PortalHistoryStore {
    public static int maximum() {
        return cn.zzydd.mcmod.rick_technology.config.ServerConfig.maxPortalHistoryPerPlayer();
    }

    private static final String ROOT_KEY = "rick_technology:portal_history";
    private static final String ENTRIES_KEY = "entries";

    public static List<PortalHistoryEntry> get(ServerPlayer player) {
        List<PortalHistoryEntry> result = new ArrayList<>();
        ListTag entries = player.getPersistentData().getCompound(ROOT_KEY)
                .getList(ENTRIES_KEY, Tag.TAG_COMPOUND);
        for (int i = 0; i < entries.size(); i++) {
            CompoundTag tag = entries.getCompound(i);
            if (!tag.hasUUID("id")) continue;
            PortalHistoryEntry.Endpoint source = endpoint(tag.getCompound("source"));
            PortalHistoryEntry.Endpoint destination = endpoint(tag.getCompound("destination"));
            if (source == null || destination == null) continue;
            result.add(new PortalHistoryEntry(tag.getUUID("id"), source, destination,
                    PortalStyle.byId(tag.getInt("style")), tag.getLong("created_at")));
        }
        return result;
    }

    /** 只解码命中的本人历史。与列表相同，缺少任一端的旧记录不能作为来源。 */
    public static PortalHistoryEntry.Endpoint endpoint(ServerPlayer player, UUID id, boolean destination) {
        var list = player.getPersistentData().getCompound(ROOT_KEY).getList(ENTRIES_KEY, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            var tag = list.getCompound(i);
            if (!tag.hasUUID("id") || !id.equals(tag.getUUID("id"))) continue;
            var from = endpoint(tag.getCompound("source"));
            var to = endpoint(tag.getCompound("destination"));
            if (from == null || to == null) return null;
            return destination ? to : from;
        }
        return null;
    }

    public static void record(ServerPlayer player, PortalHistoryEntry entry) {
        List<PortalHistoryEntry> entries = get(player);
        entries.removeIf(existing -> existing.id().equals(entry.id()));
        entries.add(0, entry);
        if (entries.size() > maximum()) {
            for(int i=maximum();i<entries.size();i++)SnapshotServer.removeHistory(player,entries.get(i).id());
            entries = new ArrayList<>(entries.subList(0, maximum()));
        }
        save(player, entries);
    }

    public static boolean delete(ServerPlayer player, UUID id) {
        List<PortalHistoryEntry> entries = get(player);
        if (!entries.removeIf(entry -> entry.id().equals(id))) return false;
        save(player, entries);
        SnapshotServer.removeHistory(player,id);
        return true;
    }

    public static void clear(ServerPlayer player) {
        SnapshotServer.clearHistory(player);
        save(player, List.of());
    }

    public static void copy(ServerPlayer from, ServerPlayer to) {
        if (from.getPersistentData().contains(ROOT_KEY, Tag.TAG_COMPOUND)) {
            to.getPersistentData().put(ROOT_KEY, from.getPersistentData().getCompound(ROOT_KEY).copy());
        }
    }

    private static PortalHistoryEntry.Endpoint endpoint(CompoundTag tag) {
        ResourceLocation dimension = ResourceLocation.tryParse(tag.getString("dimension"));
        if (dimension == null) return null;
        return new PortalHistoryEntry.Endpoint(tag.getInt("x"), tag.getInt("y"), tag.getInt("z"),
                dimension, tag.getBoolean("horizontal"));
    }

    /** Accepts live or detached player ForgeData. Retain readable dimension references even in
     * partial old entries whose missing UUID would exclude them from the player's menu. */
    public static void forEachDimension(CompoundTag playerData, Consumer<String> dimensions) {
        ListTag entries = playerData.getCompound(ROOT_KEY).getList(ENTRIES_KEY, Tag.TAG_COMPOUND);
        for (Tag value : entries) {
            CompoundTag entry = (CompoundTag) value;
            dimensions.accept(entry.getCompound("source").getString("dimension"));
            dimensions.accept(entry.getCompound("destination").getString("dimension"));
        }
    }

    private static void save(ServerPlayer player, List<PortalHistoryEntry> entries) {
        CompoundTag root = new CompoundTag();
        ListTag list = new ListTag();
        for (PortalHistoryEntry entry : entries) {
            CompoundTag tag = new CompoundTag();
            tag.putUUID("id", entry.id());
            tag.put("source", endpoint(entry.source()));
            tag.put("destination", endpoint(entry.destination()));
            tag.putInt("style", entry.style().ordinal());
            tag.putLong("created_at", entry.createdAt());
            list.add(tag);
        }
        root.put(ENTRIES_KEY, list);
        player.getPersistentData().put(ROOT_KEY, root);
        MinecraftForge.EVENT_BUS.post(new PortalReferencesChanged(player));
    }

    private static CompoundTag endpoint(PortalHistoryEntry.Endpoint endpoint) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("x", endpoint.x());
        tag.putInt("y", endpoint.y());
        tag.putInt("z", endpoint.z());
        tag.putString("dimension", endpoint.dimension().toString());
        tag.putBoolean("horizontal", endpoint.horizontal());
        return tag;
    }

    private PortalHistoryStore() {
    }
}
