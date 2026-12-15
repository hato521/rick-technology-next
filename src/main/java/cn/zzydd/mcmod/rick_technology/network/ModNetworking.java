package cn.zzydd.mcmod.rick_technology.network;

import cn.zzydd.mcmod.rick_technology.waypoint.PlayerPortalTarget;
import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import cn.zzydd.mcmod.rick_technology.advancement.ModAdvancements;
import cn.zzydd.mcmod.rick_technology.api.RickTechnologyApi;
import cn.zzydd.mcmod.rick_technology.api.PortalLifecycle;
import cn.zzydd.mcmod.rick_technology.api.PortalFire;
import cn.zzydd.mcmod.rick_technology.api.PortalTargetCommitted;
import cn.zzydd.mcmod.rick_technology.block.entity.SubAetherEmitterBlockEntity;
import cn.zzydd.mcmod.rick_technology.block.entity.EmitterRedstoneMode;
import cn.zzydd.mcmod.rick_technology.client.EmitterClientState;
import cn.zzydd.mcmod.rick_technology.client.PortalGunClientState;
import cn.zzydd.mcmod.rick_technology.client.history.PortalHistoryClientState;
import cn.zzydd.mcmod.rick_technology.client.waypoint.WaypointClientState;
import cn.zzydd.mcmod.rick_technology.history.PortalHistoryEntry;
import cn.zzydd.mcmod.rick_technology.history.PortalHistoryStore;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import cn.zzydd.mcmod.rick_technology.menu.PortalGunMenu;
import cn.zzydd.mcmod.rick_technology.menu.SubAetherEmitterMenu;
import cn.zzydd.mcmod.rick_technology.world.SubAetherInterference;
import cn.zzydd.mcmod.rick_technology.portal.PortalPairService;
import cn.zzydd.mcmod.rick_technology.portal.ModDamageTypes;
import cn.zzydd.mcmod.rick_technology.config.ServerConfig;
import cn.zzydd.mcmod.rick_technology.config.GearSettings;
import cn.zzydd.mcmod.rick_technology.waypoint.PortalWaypointStore;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.Level;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

public final class ModNetworking {
    private static final String PROTOCOL_VERSION = "18";
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            RickPortalTechnology.id("main"),
            () -> PROTOCOL_VERSION,
            PROTOCOL_VERSION::equals,
            PROTOCOL_VERSION::equals);

    static {
        // Every message is registered with an explicit network direction,
        // mirroring the 1.21.1 playToServer/playToClient registration. Forge
        // 1.20.1 validates the packet direction at the network layer
        // (NetworkHooks.validatePacketDirection) and disconnects a connection
        // that sends a message in the wrong direction, so a client forging an
        // S2C message can never reach the client-side handler on the server.
        int id = 0;
        CHANNEL.registerMessage(id++, SetPortalTargetPayload.class, SetPortalTargetPayload::encode,
                SetPortalTargetPayload::decode, SetPortalTargetPayload::handle,
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(id++, FirePortalPayload.class, FirePortalPayload::encode,
                FirePortalPayload::decode, FirePortalPayload::handle,
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(id++, SetEmitterRadiusPayload.class, SetEmitterRadiusPayload::encode,
                SetEmitterRadiusPayload::decode, SetEmitterRadiusPayload::handle,
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(id++, ClosePortalPayload.class, ClosePortalPayload::encode,
                ClosePortalPayload::decode, ClosePortalPayload::handle,
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(id++, WaypointListRequestPayload.class, WaypointListRequestPayload::encode,
                WaypointListRequestPayload::decode, WaypointListRequestPayload::handle,
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(id++, WaypointMutationPayload.class, WaypointMutationPayload::encode,
                WaypointMutationPayload::decode, WaypointMutationPayload::handle,
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(id++, WaypointOrderPayload.class, WaypointOrderPayload::encode,
                WaypointOrderPayload::decode, WaypointOrderPayload::handle,
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(id++, PortalHistoryListRequestPayload.class, PortalHistoryListRequestPayload::encode,
                PortalHistoryListRequestPayload::decode, PortalHistoryListRequestPayload::handle,
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(id++, PortalHistoryMutationPayload.class, PortalHistoryMutationPayload::encode,
                PortalHistoryMutationPayload::decode, PortalHistoryMutationPayload::handle,
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(id++, RandomPortalTargetRequestPayload.class, RandomPortalTargetRequestPayload::encode,
                RandomPortalTargetRequestPayload::decode, RandomPortalTargetRequestPayload::handle,
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(id++, WaypointListPayload.class, WaypointListPayload::encode,
                WaypointListPayload::decode, WaypointListPayload::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, PortalHistoryListPayload.class, PortalHistoryListPayload::encode,
                PortalHistoryListPayload::decode, PortalHistoryListPayload::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, RandomPortalTargetPayload.class, RandomPortalTargetPayload::encode,
                RandomPortalTargetPayload::decode, RandomPortalTargetPayload::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, EmitterSettingsAppliedPayload.class, EmitterSettingsAppliedPayload::encode,
                EmitterSettingsAppliedPayload::decode, EmitterSettingsAppliedPayload::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, MenuOpenDataPayload.class, MenuOpenDataPayload::encode,
                MenuOpenDataPayload::decode, MenuOpenDataPayload::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, PortalVisualPacket.class, PortalVisualPacket::encode,
                PortalVisualPacket::decode, PortalVisualPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, cn.zzydd.mcmod.rick_technology.config.BaseConfiguration.Snapshot.class,
                cn.zzydd.mcmod.rick_technology.config.BaseConfiguration.Snapshot::encode,
                cn.zzydd.mcmod.rick_technology.config.BaseConfiguration.Snapshot::decode,
                cn.zzydd.mcmod.rick_technology.config.BaseConfiguration.Snapshot::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, GunScreenPacket.class, GunScreenPacket::encode, GunScreenPacket::decode, GunScreenPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, FacePalette.class, FacePalette::encode, FacePalette::decode, FacePalette::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(id++, PortalShotPacket.class, PortalShotPacket::encode,
                PortalShotPacket::decode, PortalShotPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        id = RecordingPacket.register(CHANNEL, id);
        id = GearPackets.register(CHANNEL, id);
        CHANNEL.registerMessage(id++, PortalExpiryPacket.class, PortalExpiryPacket::encode, PortalExpiryPacket::decode,
                PortalExpiryPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id++, OwnedPortalsPacket.class, OwnedPortalsPacket::encode, OwnedPortalsPacket::decode,
                OwnedPortalsPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(id, AimPortalPayload.class, AimPortalPayload::encode, AimPortalPayload::decode,
                AimPortalPayload::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        SnapshotPackets.register(CHANNEL, id + 1);
    }

    public static SimpleChannel channel() {
        return CHANNEL;
    }

    public static void setTarget(SetPortalTargetPayload payload, ServerPlayer player) {
        if (player == null || !(player.containerMenu instanceof PortalGunMenu menu)
                || menu.containerId != payload.menuId() || menu.hand() != payload.hand() || !menu.stillValid(player)) return;
        ItemStack stack = player.getItemInHand(payload.hand());
        if (!(stack.getItem() instanceof PortalGunItem gun)) return;

        var target = new PortalGunData.Target(payload.x(), payload.y(), payload.z(), payload.dimension(), payload.horizontal());
        int distance = PlayerPortalTarget.clampDistance(payload.sourcePortalDistance());
        var waypoint = payload.keepWaypoint() && target.equals(PlayerPortalTarget.saved(player,stack))
                ? PlayerPortalTarget.waypoint(player,target) : payload.waypoint();
        if (!PortalTargetCommitted.select(player, payload.hand(), target, distance, payload.automatic(),waypoint)) return;
        cn.zzydd.mcmod.rick_technology.Diagnostics.debug("TARGET_COMMITTED owner={} menu={} auto={} target={} distance={}",
                player.getUUID(), menu.containerId, payload.automatic(), target, distance);
        if (!payload.automatic()) player.displayClientMessage(Component.translatable("message.rick_technology.target_saved"), true);
    }

    public static void requestWaypoints(WaypointListRequestPayload payload, ServerPlayer player) {
        if (player != null && validWaypointMenu(player, payload.hand())) {
            sendWaypoints(player, payload.hand());
        }
    }

    public static void mutateWaypoint(WaypointMutationPayload payload, ServerPlayer player) {
        if (player == null || !validWaypointMenu(player, payload.hand())) return;
        if (payload.action() != WaypointMutationPayload.Action.DELETE) {
            var dimensionKey = ResourceKey.create(Registries.DIMENSION, payload.dimension());
            if (player.server.getLevel(dimensionKey) == null
                    || !Level.isInSpawnableBounds(new BlockPos(
                    payload.x(), payload.y(), payload.z()))) return;
        }
        var click = player.level().dimension().location().equals(payload.dimension())
                && player.blockPosition().equals(new BlockPos(payload.x(),payload.y(),payload.z())) ? payload.capture() : null;
        switch (payload.action()) {
            case CREATE -> PortalWaypointStore.create(player, payload.name(), payload.x(), payload.y(), payload.z(),
                    payload.dimension(), payload.horizontal(), payload.color(),click);
            case UPDATE -> PortalWaypointStore.update(player, payload.id(), payload.name(), payload.x(), payload.y(), payload.z(),
                    payload.dimension(), payload.horizontal(), payload.color(),click);
            case DELETE -> PortalWaypointStore.delete(player, payload.id());
        }
        sendWaypoints(player, payload.hand());
    }

    public static void orderWaypoint(WaypointOrderPayload payload, ServerPlayer player) {
        if (player == null || !validWaypointMenu(player, payload.hand())) return;
        switch (payload.action()) {
            case MOVE_UP -> PortalWaypointStore.move(player, payload.id(), -1);
            case MOVE_DOWN -> PortalWaypointStore.move(player, payload.id(), 1);
            case PLACE -> {
                if (PortalWaypointStore.sortMode(player) == cn.zzydd.mcmod.rick_technology.waypoint.WaypointSortMode.CUSTOM
                        && ((PortalGunMenu)player.containerMenu).stillValid(player))
                    PortalWaypointStore.place(player, payload.id(), payload.before());
            }
            case SET_SORT -> PortalWaypointStore.setSort(player, payload.sortMode(), payload.descending());
        }
        sendWaypoints(player, payload.hand());
    }

    public static void requestPortalHistory(PortalHistoryListRequestPayload payload, ServerPlayer player) {
        if (player != null && validWaypointMenu(player, payload.hand())) {
            sendPortalHistory(player, payload.hand(), payload.offset());
        }
    }

    public static void mutatePortalHistory(PortalHistoryMutationPayload payload, ServerPlayer player) {
        if (player == null || !validWaypointMenu(player, payload.hand())) return;
        if (payload.action() == PortalHistoryMutationPayload.Action.CLEAR) PortalHistoryStore.clear(player);
        else PortalHistoryStore.delete(player, payload.id());
        sendPortalHistory(player, payload.hand(), 0);
    }

    public static void requestRandomTarget(RandomPortalTargetRequestPayload payload, ServerPlayer player) {
        if (player == null || !(player.containerMenu instanceof PortalGunMenu menu)
                || menu.hand() != payload.hand() || !menu.stillValid(player)) return;
        ItemStack stack = player.getItemInHand(payload.hand());
        if (!(stack.getItem() instanceof PortalGunItem gun)) return;
        ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, payload.dimension());
        ServerLevel level = player.server.getLevel(key);
        if (level == null || !ServerConfig.allowsPortalDimensions(gun.tier(),player.level().dimension(),key)) {
            sendRandomTarget(player,new RandomPortalTargetPayload(payload.hand(),payload.dimension(),RandomPortalTargetPayload.Result.DIMENSION,0,0,0));
            return;
        }

        int range = GearSettings.randomRange(player,gun.tier());
        var border=level.getWorldBorder();
        var coordinates=RandomTargetCoordinates.sample(ThreadLocalRandom.current(),player.getX(),player.getY(),player.getZ(),range,
                randomAxis(border.getMinX(),border.getMaxX()),
                new RandomTargetCoordinates.Axis(Math.max(Level.MIN_ENTITY_SPAWN_Y,level.getMinBuildHeight()),
                        Math.min(Level.MAX_ENTITY_SPAWN_Y,level.getMaxBuildHeight())-1),
                randomAxis(border.getMinZ(),border.getMaxZ()));
        cn.zzydd.mcmod.rick_technology.Diagnostics.debug("RANDOM_TARGET player={} tier={} dimension={} range={} coordinates={}",
                player.getUUID(),gun.tier(),key.location(),range,coordinates);
        if(coordinates==null){
            sendRandomTarget(player,new RandomPortalTargetPayload(payload.hand(),payload.dimension(),RandomPortalTargetPayload.Result.EMPTY,0,0,0));
            return;
        }
        sendRandomTarget(player,new RandomPortalTargetPayload(payload.hand(),payload.dimension(),RandomPortalTargetPayload.Result.SELECTED,
                coordinates.x(),coordinates.y(),coordinates.z()));
    }

    private static void sendRandomTarget(ServerPlayer player,RandomPortalTargetPayload result) {
        CHANNEL.send(PacketDistributor.PLAYER.with(()->player),result);
    }

    private static RandomTargetCoordinates.Axis randomAxis(double min,double max) {
        // WorldBorder.isWithinBounds(BlockPos) includes blocks whose one-block width overlaps its interior.
        return new RandomTargetCoordinates.Axis(Math.max(-Level.MAX_LEVEL_SIZE,(int)Math.floor(min)),
                Math.min(Level.MAX_LEVEL_SIZE-1,(int)Math.ceil(max)-1));
    }

    private static boolean validWaypointMenu(ServerPlayer player, InteractionHand hand) {
        return player.containerMenu instanceof PortalGunMenu menu && menu.hand() == hand
                && player.getItemInHand(hand).getItem() instanceof PortalGunItem;
    }

    private static void sendWaypoints(ServerPlayer player, InteractionHand hand) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new WaypointListPayload(
                hand, ServerConfig.maxWaypointsPerPlayer(), PortalWaypointStore.sortMode(player),
                PortalWaypointStore.sortDescending(player), PortalWaypointStore.get(player)));
    }

    private static void sendPortalHistory(ServerPlayer player, InteractionHand hand, int offset) {
        List<PortalHistoryEntry> history = PortalHistoryStore.get(player);
        int start = Mth.clamp(offset, 0, history.size());
        int end = Math.min(history.size(), start + PortalHistoryListPayload.PAGE_SIZE);
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new PortalHistoryListPayload(
                hand, start, history.size(), List.copyOf(history.subList(start, end))));
    }

    public static void fire(FirePortalPayload payload, ServerPlayer player) {
        if (player == null || cn.zzydd.mcmod.rick_technology.portal.PortalPeek.isObserving(player)) return;
        ItemStack stack = player.getItemInHand(payload.hand());
        if (!(stack.getItem() instanceof PortalGunItem gun)) return;
        var nativeTarget = PlayerPortalTarget.saved(player, stack);
        var intent = PortalLifecycle.post(new PortalFire.Intent(player, stack, nativeTarget));
        var target = intent.target();
        if (target == null) {
            GunScreenPacket.reject(player,stack,PortalLifecycle.ScreenBlock.UNAVAILABLE);
            player.displayClientMessage(Component.translatable("message.rick_technology.target_missing"), true);
            return;
        }
        if (!PortalPairService.allowsSaveRoute(gun.tier(), player.level().dimension().location(), target.dimension())) {
            GunScreenPacket.reject(player,stack,PortalLifecycle.ScreenBlock.UNAVAILABLE);
            player.displayClientMessage(Component.translatable(
                    "message.rick_technology.external_requires_yellow"), true);
            return;
        }
        if (player.getCooldowns().isOnCooldown(stack.getItem())) return;
        if (!intent.emergency() && PortalPairService.isPreparing(player)) return;
        var account = PortalLifecycle.account(stack);
        // An overload is still a firing attempt, so it must not be possible
        // without the energy and portal-fluid charge required for one shot.
        if (account.availableEnergy(stack) < gun.tier().defaultOpenEnergyCost()) {
            player.displayClientMessage(Component.translatable("message.rick_technology.energy_low"), true);
            return;
        }
        if (account.availableFluid(stack) <= 0) {
            player.displayClientMessage(Component.translatable("message.rick_technology.fluid_empty"), true);
            return;
        }
        if (gun.tier() == PortalGunTier.PROTOTYPE && isPrototypeOverRange(player, target)) {
            ModAdvancements.grant(player, ModAdvancements.FOOLS_RUSH_IN);
            PortalGunData.setEnergy(stack, 0, gun.tier());
            PortalGunData.setFluid(stack, 0, gun.tier());
            player.displayClientMessage(Component.translatable("message.rick_technology.prototype_overload"), true);
            var damageType = player.level().registryAccess().registryOrThrow(Registries.DAMAGE_TYPE)
                    .getHolderOrThrow(ModDamageTypes.PORTAL_OVERLOAD);
            var damageSource = new DamageSource(damageType);
            // Explosion#getEntities deliberately excludes its source entity. Keep the player as
            // the visual/block explosion source, then apply the overload's exact base damage
            // separately so normal armor reduction still applies and our death message is used.
            player.level().explode(player, damageSource, new ExplosionDamageCalculator(),
                    player.getX(), player.getY() + 0.75, player.getZ(), 5.0F, false,
                    ServerConfig.prototypeOverloadBreaksBlocks()
                            ? Level.ExplosionInteraction.BLOCK
                            : Level.ExplosionInteraction.NONE);
            player.hurt(damageSource, 40.0F);
            return;
        }
        SubAetherInterference.Strength interference = strongestInterference(player, target);
        if (interference.blocks(gun.tier().bypassesInterference())) {
            GunScreenPacket.reject(player,stack,PortalLifecycle.ScreenBlock.JAMMED);
            Component message = interference == SubAetherInterference.Strength.SUPER_AETHER
                    ? Component.translatable("message.rick_technology.super_interference_blocked",
                            "§kINTERFERENCE§r")
                    : Component.translatable("message.rick_technology.interference_blocked");
            player.displayClientMessage(message, true);
            return;
        }
        var shotSettings = cn.zzydd.mcmod.rick_technology.portal.PortalShotSettings.capture(player, gun.tier());
        var route = PortalLifecycle.post(new PortalFire.Route(player, stack, payload.hand()));
        // Capture the provenance before extension routers can defer or resolve a dimension.
        var point = target == nativeTarget && !intent.emergency() ? PlayerPortalTarget.waypoint(player,target) : null;
        PortalPairService.OpenResult result = route.open(target, success -> asyncFireResult(player, stack, success),
                (resolved, callback) -> {
                    var request = new PortalLifecycle.Requested(player,stack,gun,resolved,payload.hand(),intent.emergency(),shotSettings);
                    request.waypoint=point;
                    return PortalPairService.open(request,callback);
                });
        if (result == PortalPairService.OpenResult.OPENED) {
            player.getCooldowns().addCooldown(stack.getItem(), 10);
            GunScreenPacket.opened(player,stack);
            player.displayClientMessage(Component.translatable("message.rick_technology.portal_opened"), true);
        } else if (result == PortalPairService.OpenResult.PREPARING) {
            player.displayClientMessage(
                    Component.translatable("message.rick_technology.portal_opened_generating"), true);
        } else if (result == PortalPairService.OpenResult.FAILED) {
            GunScreenPacket.reject(player,stack,PortalLifecycle.ScreenBlock.UNAVAILABLE);
            player.displayClientMessage(Component.translatable("message.rick_technology.portal_failed"), true);
        }
    }

    private static void asyncFireResult(ServerPlayer player, ItemStack gun, boolean success) {
        if (success) return;
        GunScreenPacket.reject(player,gun,PortalLifecycle.ScreenBlock.UNAVAILABLE);
        Component notice = GunScreenPacket.failureNotice(Component.translatable("message.rick_technology.portal_failed"));
        // The addon scopes its native failure feedback to this message call and the synchronous one in fire().
        if (notice != null) player.displayClientMessage(notice,true);
    }

    private static boolean isPrototypeOverRange(ServerPlayer player, PortalGunData.Target target) {
        if (!target.dimension().equals(player.level().dimension().location())) return true;
        double dx = target.x() + 0.5 - player.getX();
        double dy = target.y() + 0.5 - player.getY();
        double dz = target.z() + 0.5 - player.getZ();
        double max = PortalGunTier.PROTOTYPE.defaultMaxRange();
        return dx * dx + dy * dy + dz * dz > max * max;
    }

    static SubAetherInterference.Strength strongestInterference(
            ServerPlayer player, PortalGunData.Target target) {
        SubAetherInterference.Strength source = SubAetherInterference.strengthAt(
                (ServerLevel) player.level(), player.getX(), player.getY(), player.getZ());
        SubAetherInterference.Strength destination = targetInterference(player, target);
        return source.ordinal() >= destination.ordinal() ? source : destination;
    }

    private static SubAetherInterference.Strength targetInterference(ServerPlayer player, PortalGunData.Target target) {
        var targetKey = ResourceKey.create(Registries.DIMENSION, target.dimension());
        ServerLevel targetLevel = player.server.getLevel(targetKey);
        return targetLevel == null ? SubAetherInterference.Strength.NONE : SubAetherInterference.strengthAt(
                targetLevel, target.x() + 0.5, target.y() + 0.5, target.z() + 0.5);
    }

    public static void setEmitterRadius(SetEmitterRadiusPayload payload, ServerPlayer player) {
        if (player == null || !(player.containerMenu instanceof SubAetherEmitterMenu menu)
                || !menu.pos().equals(payload.pos())) return;
        if (player.blockPosition().distSqr(payload.pos()) > 64.0) return;
        if (player.level().getBlockEntity(payload.pos()) instanceof SubAetherEmitterBlockEntity emitter) {
            emitter.setRadius(payload.radius());
            emitter.setRedstoneMode(EmitterRedstoneMode.byId(payload.redstoneMode()));
            CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new EmitterSettingsAppliedPayload(
                    payload.pos(), emitter.radius(), emitter.redstoneMode().ordinal()));
            player.displayClientMessage(Component.translatable("message.rick_technology.emitter_updated",
                    "§6" + emitter.radius()), true);
        }
    }

    /**
     * All S2C logic lives here, mirroring the 1.21.1 ModNetworking receive*
     * methods. The per-direction registration (PLAY_TO_CLIENT) already rejects
     * packets sent in the wrong direction at the network layer: Forge's
     * NetworkHooks.validatePacketDirection disconnects the sender, so a client
     * forging one of these messages can never reach this code on the server.
     */
    public static void closePortal(ClosePortalPayload payload, ServerPlayer player) {
        if (player == null) return;
        switch (payload.action()) {
            case HOLD -> PortalPairService.holdCloseByOwnerInput(player, payload.pair(), payload.all());
            case RELEASE -> PortalPairService.releaseCloseByOwnerInput(player);
            case TAP -> {
                if (payload.all()) PortalPairService.closeAllByOwnerInput(player);
                else if (payload.pair() != null) PortalPairService.closeByOwnerInput(player, payload.pair());
            }
        }
    }

    public static void receiveWaypoints(WaypointListPayload payload) {
        WaypointClientState.receive(payload);
    }

    public static void receivePortalHistory(PortalHistoryListPayload payload) {
        PortalHistoryClientState.receive(payload);
    }

    public static void receiveRandomTarget(RandomPortalTargetPayload payload) {
        PortalGunClientState.receive(payload);
    }

    public static void receiveEmitterSettings(EmitterSettingsAppliedPayload payload) {
        EmitterClientState.receive(payload);
    }

    public static void receiveMenuOpen(MenuOpenDataPayload payload) {
        EmitterClientState.receiveMenuOpen(payload);
    }

    private ModNetworking() {
    }
}
