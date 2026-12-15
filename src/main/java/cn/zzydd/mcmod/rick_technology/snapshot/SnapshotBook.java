package cn.zzydd.mcmod.rick_technology.snapshot;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static cn.zzydd.mcmod.rick_technology.network.SnapshotPackets.*;

/** Only small identity and status records live in SavedData. The insertion order is the
 * server's opening order, independent of asynchronous photo arrival or wall clock changes. */
final class SnapshotBook extends SavedData {
    final Map<UUID,UUID> revisions = new LinkedHashMap<>();
    final Map<UUID,History> history = new LinkedHashMap<>();
    long bytes;
    static final class History {
        int flags=TRACKED;
        int source,destination;
        boolean writing;
        long size(){return (long)source+destination;}
    }

    static SnapshotBook of(MinecraftServer server, UUID owner) {
        return server.overworld().getDataStorage().computeIfAbsent(SnapshotBook::load,SnapshotBook::new,
                "rick_technology_photos_"+owner);
    }
    UUID revision(UUID id){ return revisions.getOrDefault(id,id); }

    private static SnapshotBook load(CompoundTag tag) {
        var result=new SnapshotBook();
        for(var item:tag.getList("points",Tag.TAG_COMPOUND)){
            var point=(CompoundTag)item;
            if(point.hasUUID("id")&&point.hasUUID("revision"))
                result.revisions.put(point.getUUID("id"),point.getUUID("revision"));
        }
        for(var item:tag.getList("history",Tag.TAG_COMPOUND)) {
            var row=(CompoundTag)item;
            if(!row.hasUUID("id"))continue;
            History h=new History();
            h.flags=row.getInt("flags");
            h.source=Math.max(0,row.getInt("from"));
            h.destination=Math.max(0,row.getInt("to"));
            result.history.put(row.getUUID("id"),h);
            result.bytes+=h.size();
        }
        return result;
    }
    @Override public CompoundTag save(CompoundTag tag) {
        var points=new ListTag();
        revisions.forEach((id,revision)->{
            var row=new CompoundTag();
            row.putUUID("id",id);
            row.putUUID("revision",revision);
            points.add(row);
        });
        tag.put("points",points);
        var rows=new ListTag();
        history.forEach((id,h)->{
            var row=new CompoundTag();
            row.putUUID("id",id);
            row.putInt("flags",h.flags);
            row.putInt("from",h.source);
            row.putInt("to",h.destination);
            rows.add(row);
        });
        tag.put("history",rows);
        return tag;
    }
}
