package cn.zzydd.mcmod.rick_technology.menu;

import cn.zzydd.mcmod.rick_technology.waypoint.PlayerPortalTarget;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import cn.zzydd.mcmod.rick_technology.registry.ModMenus;
import cn.zzydd.mcmod.rick_technology.network.HistoryBookmark;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.item.ItemStack;

public final class PortalGunMenu extends AbstractContainerMenu {
    // 新菜单有独立的请求序号。关闭菜单即结束这次历史收藏会话。
    public final HistoryBookmark bookmarks = new HistoryBookmark();
    // 会话随菜单一起失效，无需逐刻维护纸条、背包或展示框索引。
    public final cn.zzydd.mcmod.rick_technology.network.NoteSession notes =
            new cn.zzydd.mcmod.rick_technology.network.NoteSession();
    private final Inventory inventory;
    private final ItemStack originalGun;
    private final java.util.Map<net.minecraft.resources.ResourceLocation, SplitIntData> values = new java.util.HashMap<>();
    private final InteractionHand hand;
    private final PortalGunTier tier;
    private final PortalGunData.Target initialTarget;
    private final int initialSourcePortalDistance;
    private final SplitIntData energyData;
    private final DataSlot fluidData = DataSlot.standalone();

    public PortalGunMenu(int id, Inventory inventory, FriendlyByteBuf buffer) {
        this(id, inventory, buffer.readEnum(InteractionHand.class),
                new PortalGunData.Target(buffer.readInt(), buffer.readInt(), buffer.readInt(),
                        buffer.readResourceLocation(), buffer.readBoolean()), buffer.readVarInt());
    }

    public static void open(net.minecraft.server.level.ServerPlayer player, InteractionHand hand) {
        var target = PlayerPortalTarget.target(player, player.getItemInHand(hand), player.level().dimension().location());
        int distance = PlayerPortalTarget.distance(player);
        // Finish a previous inventory handoff without sending a client close/re-grab between screens.
        if (player.containerMenu != player.inventoryMenu) player.doCloseContainer();
        net.minecraftforge.network.NetworkHooks.openScreen(player, new net.minecraft.world.SimpleMenuProvider(
                (id, inventory, ignored) -> new PortalGunMenu(id, inventory, hand, target, distance),
                net.minecraft.network.chat.Component.translatable("container.rick_technology.portal_gun")), buf -> {
            buf.writeEnum(hand);
            buf.writeInt(target.x());
            buf.writeInt(target.y());
            buf.writeInt(target.z());
            buf.writeResourceLocation(target.dimension());
            buf.writeBoolean(target.horizontal());
            buf.writeVarInt(distance);
        });
    }

    public PortalGunMenu(int id, Inventory inventory, InteractionHand hand, PortalGunData.Target initialTarget,
                         int initialSourcePortalDistance) {
        super(ModMenus.PORTAL_GUN.get(), id);
        this.inventory = inventory;
        this.hand = hand;
        ItemStack stack = inventory.player.getItemInHand(hand);
        this.originalGun = stack;
        this.tier = stack.getItem() instanceof PortalGunItem gun ? gun.tier() : PortalGunTier.PROTOTYPE;
        this.initialTarget = initialTarget;
        this.initialSourcePortalDistance = Math.max(PortalGunData.minSourcePortalDistance(),
                Math.min(initialSourcePortalDistance, PortalGunData.maxSourcePortalDistance()));

        energyData = inventory.player.level().isClientSide
                ? SplitIntData.client(PortalGunData.energy(stack))
                : SplitIntData.server(() -> PortalGunData.energy(inventory.player.getItemInHand(hand)));
        addDataSlot(energyData.lowSlot());
        addDataSlot(energyData.highSlot());
        addDataSlot(fluidData).set(PortalGunData.fluid(stack));
        PortalPanelApi.initialize(this, inventory.player);
    }

    /** Called in the same order on both sides during menu construction. Only the server evaluates the supplier. */
    public void addValue(net.minecraft.resources.ResourceLocation id, java.util.function.IntSupplier source) {
        SplitIntData data = inventory.player.level().isClientSide ? SplitIntData.client(0) : SplitIntData.server(source);
        if (values.putIfAbsent(id, data) != null) throw new IllegalArgumentException("Duplicate panel value " + id);
        addDataSlot(data.lowSlot());
        addDataSlot(data.highSlot());
    }

    public int value(net.minecraft.resources.ResourceLocation id) {
        var data = values.get(id);
        return data == null ? 0 : data.get();
    }

    public ItemStack gun() {
        return inventory.player.getItemInHand(hand);
    }

    public InteractionHand hand() { return hand; }
    public PortalGunTier tier() { return tier; }
    public PortalGunData.Target initialTarget() { return initialTarget; }
    public int initialSourcePortalDistance() { return initialSourcePortalDistance; }
    public int energy() { return energyData.get(); }
    public int fluid() { return fluidData.get(); }

    @Override
    public void broadcastChanges() {
        if (!inventory.player.level().isClientSide) {
            ItemStack gunStack = inventory.player.getItemInHand(hand);
            fluidData.set(PortalGunData.fluid(gunStack));
            if (inventory.player instanceof net.minecraft.server.level.ServerPlayer player && player.containerMenu == this)
                {
                    PortalPanelApi.synchronize(this, player);
                    cn.zzydd.mcmod.rick_technology.network.RecordingPacket.sync(player);
                }
        }
        super.broadcastChanges();
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player player) {
        return player == inventory.player && player.isAlive() && (player.level().isClientSide || gun() == originalGun)
                && gun().getItem() instanceof PortalGunItem gun && gun.tier() == tier;
    }

}
