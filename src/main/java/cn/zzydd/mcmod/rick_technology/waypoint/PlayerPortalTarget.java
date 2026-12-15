package cn.zzydd.mcmod.rick_technology.waypoint;

import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData;
import cn.zzydd.mcmod.rick_technology.api.PortalTargetCommitted;
import cn.zzydd.mcmod.rick_technology.api.PortalLifecycle;
import cn.zzydd.mcmod.rick_technology.api.RickTechnologyApi;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem;
import cn.zzydd.mcmod.rick_technology.portal.PortalPairService;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import java.util.UUID;
import javax.annotation.Nullable;

/** Same player/save and clone lifetime as waypoints. An old gun has no evidence of who set its coordinates. */
public final class PlayerPortalTarget {
    private static final String KEY = "rick_technology:portal_target";

    public static PortalGunData.Target saved(ServerPlayer player) {
        return saved(player, ItemStack.EMPTY);
    }

    /** Gun-specific reads still use the owner's shared coordinates, facing and distance. */
    public static PortalGunData.Target saved(ServerPlayer player, ItemStack gun) {
        if (!hasTarget(player)) return null;
        CompoundTag data = player.getPersistentData().getCompound(KEY);
        String address = data.getString("dimension");
        if (gun.getItem() instanceof PortalGunItem item && data.contains("gunDimensions", Tag.TAG_COMPOUND)) {
            var dimensions = data.getCompound("gunDimensions");
            String tier = item.tier().itemId();
            if (dimensions.contains(tier, Tag.TAG_STRING)) address = dimensions.getString(tier);
        }
        ResourceLocation dimension = ResourceLocation.tryParse(address);
        if (dimension == null || dimension.getPath().isEmpty()) return null;
        return new PortalGunData.Target(data.getInt("x"), data.getInt("y"), data.getInt("z"),
                dimension, data.getBoolean("horizontal"));
    }

    public static boolean hasTarget(ServerPlayer player) {
        return player.getPersistentData().contains(KEY, Tag.TAG_COMPOUND);
    }

    public static PortalGunData.Target target(ServerPlayer player, ResourceLocation fallback) {
        return target(player, ItemStack.EMPTY, fallback);
    }

    public static PortalGunData.Target target(ServerPlayer player, ItemStack gun, ResourceLocation fallback) {
        var saved = saved(player, gun);
        return saved == null ? new PortalGunData.Target(0, 64, 0, fallback, false) : saved;
    }

    public static int distance(ServerPlayer player) {
        CompoundTag data = player.getPersistentData().getCompound(KEY);
        return data.contains("distance", Tag.TAG_INT) ? clampDistance(data.getInt("distance"))
                : PortalGunData.defaultSourcePortalDistance();
    }

    public static int clampDistance(int distance) {
        return Math.max(PortalGunData.minSourcePortalDistance(), Math.min(distance, PortalGunData.maxSourcePortalDistance()));
    }

    public static void save(ServerPlayer player, PortalGunData.Target target, int distance) {
        player.getPersistentData().put(KEY, encode(target, distance));
    }

    public static boolean commit(ServerPlayer player, InteractionHand hand, PortalGunData.Target target,
                                 int distance, boolean automatic) {
        return commit(player,hand,target,distance,automatic,null);
    }

    public static boolean matches(ServerPlayer player, UUID id, PortalGunData.Target target) {
        return PortalWaypointStore.get(player).stream().anyMatch(p -> p.id().equals(id)
                && p.x()==target.x() && p.y()==target.y() && p.z()==target.z()
                && p.horizontal()==target.horizontal() && p.dimension().equals(target.dimension()));
    }

    public static @Nullable UUID waypoint(ServerPlayer player, PortalGunData.Target target) {
        var data = player.getPersistentData().getCompound(KEY);
        if (target==null || !data.hasUUID("waypoint")) return null;
        UUID id = data.getUUID("waypoint");
        return matches(player,id,target) ? id : null;
    }

    static void detach(ServerPlayer player, UUID id) {
        var data = player.getPersistentData().getCompound(KEY);
        if (data.hasUUID("waypoint") && id.equals(data.getUUID("waypoint"))) data.remove("waypoint");
    }

    public static boolean commit(ServerPlayer player, InteractionHand hand, PortalGunData.Target target,
                                 int distance, boolean automatic, @Nullable UUID waypoint) {
        var previous = player.getPersistentData().getCompound(KEY);
        var data = encode(target, distance);
        if (waypoint != null) data.putUUID("waypoint",waypoint);
        if (player.getItemInHand(hand).getItem() instanceof PortalGunItem gun) {
            setSharedDimensions(data, previous, target.dimension(), gun);
        }
        // A green selection of an external favorite can change routing even at identical coordinates.
        boolean changed = !data.equals(previous);
        if (automatic && !changed) return false;
        PortalPairService.cancelRequest(player);
        if (changed) {
            player.getPersistentData().put(KEY, data);
            if (data.contains("gunDimensions") || previous.contains("gunDimensions"))
                cn.zzydd.mcmod.rick_technology.Diagnostics.debug("TARGET_SHARED_DIMENSIONS owner={} selected={} perGun={}",
                        player.getUUID(), data.getString("dimension"), data.getCompound("gunDimensions"));
        }
        PortalLifecycle.post(new PortalTargetCommitted(player, hand, automatic));
        return true;
    }

    private static void setSharedDimensions(CompoundTag data, CompoundTag previous, ResourceLocation selected,
                                            PortalGunItem gun) {
        var prior = previous.getCompound("gunDimensions");
        if (selected.toString().equals(prior.getString(gun.tier().itemId()))) {
            // Editing the green panel's coordinates must not overwrite the yellow gun's save ID.
            data.putString("dimension", previous.getString("dimension"));
            data.put("gunDimensions", prior.copy());
            return;
        }
        var overrides = RickTechnologyApi.sharedTargetDimensions(selected, gun.tier());
        if (overrides.isEmpty()) return;
        var dimensions = new CompoundTag();
        overrides.forEach((tier, dimension) -> dimensions.putString(tier.itemId(), dimension.toString()));
        data.put("gunDimensions", dimensions);
    }

    private static CompoundTag encode(PortalGunData.Target target, int distance) {
        var data = new CompoundTag();
        data.putInt("x", target.x());
        data.putInt("y", target.y());
        data.putInt("z", target.z());
        data.putString("dimension", target.dimension().toString());
        data.putBoolean("horizontal", target.horizontal());
        data.putInt("distance", clampDistance(distance));
        return data;
    }

    static void copy(ServerPlayer from, ServerPlayer to) {
        if (hasTarget(from)) to.getPersistentData().put(KEY, from.getPersistentData().getCompound(KEY).copy());
    }

    private PlayerPortalTarget() {}
}
