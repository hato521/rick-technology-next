package cn.zzydd.mcmod.rick_technology.api;

import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData;
import cn.zzydd.mcmod.rick_technology.waypoint.PlayerPortalTarget;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.Cancelable;
import net.minecraftforge.common.MinecraftForge;
import cn.zzydd.mcmod.rick_technology.config.ServerConfig;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;

/** Server thread, after an accepted manual choice or a changed automatic submission. */
public final class PortalTargetCommitted extends Event {
    public final ServerPlayer player;
    public final InteractionHand hand;
    public final boolean automatic;

    /** Commits an already authorized selection on the server thread. A manual confirmation
     * supersedes a pending shot even when the stored coordinates and distance are identical. */
    public static boolean commit(ServerPlayer player, InteractionHand hand, PortalGunData.Target target,
                                 int sourceDistance, boolean automatic) {
        return PlayerPortalTarget.commit(player, hand, target, sourceDistance, automatic);
    }

    /** Callers validate their menu or shortcut session and original hand first. Both inputs
     * then apply the same dimension policy before replacing a player's pending intent. */
    public static boolean select(ServerPlayer player, InteractionHand hand, PortalGunData.Target target,
                                 int distance, boolean automatic) {
        return select(player, hand, target, distance, automatic, null);
    }

    /** The native picker and the addon's wheel submit the original entry identity together
     * with the displayed address. A stale selection must not acquire another point's image. */
    public static boolean select(ServerPlayer player, InteractionHand hand, PortalGunData.Target target,
                                 int distance, boolean automatic, @javax.annotation.Nullable java.util.UUID waypoint) {
        if (!(player.getItemInHand(hand).getItem() instanceof PortalGunItem gun)) return false;
        if (waypoint != null && !PlayerPortalTarget.matches(player, waypoint, target)) return false;
        Selecting selecting = new Selecting(player, hand, target);
        if (MinecraftForge.EVENT_BUS.post(selecting)) return false;
        if (!target.equals(selecting.target)) waypoint = null;
        target = selecting.target;
        var source = player.level().dimension();
        ResourceKey<Level> destination = ResourceKey.create(Registries.DIMENSION, target.dimension());
        boolean external = RickTechnologyApi.isExternalDimension(source.location())
                || RickTechnologyApi.isExternalDimension(target.dimension());
        boolean allowed = external ? ServerConfig.allowsDimensionPair(source, destination)
                : ServerConfig.allowsPortalDimensions(gun.tier(), source, destination);
        if (!allowed || target.y() < player.level().getMinBuildHeight() - 64 || target.y() > player.level().getMaxBuildHeight()) {
            player.displayClientMessage(Component.translatable("message.rick_technology.target_rejected"), true);
            return false;
        }
        return PlayerPortalTarget.commit(player, hand, target, PlayerPortalTarget.clampDistance(distance), automatic, waypoint);
    }

    /** Extensions may reject their own routes or normalize an address before native validation. */
    @Cancelable
    public static final class Selecting extends Event {
        public final ServerPlayer player;
        public final InteractionHand hand;
        public PortalGunData.Target target;
        private Selecting(ServerPlayer player, InteractionHand hand, PortalGunData.Target target) {
            this.player = player;
            this.hand = hand;
            this.target = target;
        }
    }

    public PortalTargetCommitted(ServerPlayer player, InteractionHand hand, boolean automatic) {
        this.player = player;
        this.hand = hand;
        this.automatic = automatic;
    }
}
