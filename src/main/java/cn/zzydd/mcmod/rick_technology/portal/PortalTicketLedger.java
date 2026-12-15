package cn.zzydd.mcmod.rick_technology.portal;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Authoritative list of portal entities that are allowed to own persistent chunk
 * tickets. The one-time bootstrap preserves tickets created by builds from before
 * this ledger existed. Forge 1.20.1 SavedData uses a load Function + constructor
 * Supplier instead of the NeoForge Factory style.
 */
public final class PortalTicketLedger extends SavedData {
    private static final String DATA_NAME = "rick_technology_portal_ticket_ledger";

    private final Set<UUID> owners = new LinkedHashSet<>();
    private boolean initialized;

    public static PortalTicketLedger get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(PortalTicketLedger::load, PortalTicketLedger::new, DATA_NAME);
    }

    public boolean initialized() {
        return initialized;
    }

    public void importExisting(Collection<UUID> existingOwners) {
        initialized = true;
        boolean changed = false;
        for (UUID owner : existingOwners) {
            if (owners.add(owner)) changed = true;
        }
        if (changed) setDirty();
    }

    public boolean contains(UUID owner) {
        return owners.contains(owner);
    }

    public void add(UUID owner) {
        initialized = true;
        if (owners.add(owner)) setDirty();
    }

    public void remove(UUID owner) {
        if (owners.remove(owner)) setDirty();
    }

    private static PortalTicketLedger load(CompoundTag tag) {
        PortalTicketLedger ledger = new PortalTicketLedger();
        ledger.initialized = tag.getBoolean("Initialized");
        ListTag list = tag.getList("Owners", Tag.TAG_STRING);
        for (int i = 0; i < list.size(); i++) {
            try {
                ledger.owners.add(UUID.fromString(list.getString(i)));
            } catch (IllegalArgumentException ignored) {
            }
        }
        return ledger;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putBoolean("Initialized", initialized);
        ListTag list = new ListTag();
        for (UUID owner : owners) list.add(StringTag.valueOf(owner.toString()));
        tag.put("Owners", list);
        return tag;
    }
}
