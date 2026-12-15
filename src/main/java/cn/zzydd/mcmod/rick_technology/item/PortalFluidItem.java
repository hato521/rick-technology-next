package cn.zzydd.mcmod.rick_technology.item;

import cn.zzydd.mcmod.rick_technology.api.PortalFluidTransferEvent;
import cn.zzydd.mcmod.rick_technology.config.ServerConfig;
import cn.zzydd.mcmod.rick_technology.item.gun.*;
import cn.zzydd.mcmod.rick_technology.registry.ModItems;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.MinecraftForge;
import java.util.List;

public final class PortalFluidItem extends Item {
    private static final String CONTENTS = "rick_technology:bottle_uses";
    private final PortalGunTier tier;

    public PortalFluidItem(PortalGunTier tier, Properties properties) {
        super(properties);
        this.tier = tier;
    }

    public int contents(ItemStack bottle) {
        // 【迁移】 LEGACY_1_0_1_MIGRATION: reagent stacks formerly recorded no quantity.
        if (bottle.getTag() == null || !bottle.getTag().contains(CONTENTS, Tag.TAG_INT)) return tier.defaultFuelCapacity();
        return Math.max(0, bottle.getTag().getInt(CONTENTS));
    }

    public boolean isFull(ItemStack bottle) {
        return contents(bottle) == tier.defaultFuelCapacity();
    }

    public int capacity() { return tier.defaultFuelCapacity(); }

    /** Initialize a newly produced bottle with an actual, whole number of uses. */
    public void fillBottle(ItemStack bottle, int uses) {
        if (!bottle.is(this) || uses < 0 || uses > capacity()) throw new IllegalArgumentException("Invalid bottle fill");
        bottle.getOrCreateTag().putInt(CONTENTS, uses);
    }

    public void initializeFull(ItemStack bottle) {
        if (bottle.getTag() == null || !bottle.getTag().contains(CONTENTS, Tag.TAG_INT))
            bottle.getOrCreateTag().putInt(CONTENTS, tier.defaultFuelCapacity());
    }

    @Override
    public void onCraftedBy(ItemStack stack, Level level, Player player) {
        super.onCraftedBy(stack, level, player);
        if (!level.isClientSide) initializeFull(stack);
    }

    @Override
    public void appendHoverText(ItemStack stack, Level level, List<Component> lines, TooltipFlag flags) {
        lines.add(Component.translatable("tooltip.rick_technology.bottle_uses", contents(stack), tier.defaultFuelCapacity()));
    }

    public static boolean acceptsBottle(ItemStack bottle, PortalGunTier tier) {
        return bottle.is(Items.GLASS_BOTTLE) || (bottle.getItem() instanceof PortalFluidItem fluid && fluid.tier == tier);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResultHolder.pass(player.getItemInHand(hand));
        var gun = player.getOffhandItem();
        if (!(gun.getItem() instanceof PortalGunItem item) || item.tier() != tier)
            return fail(player, "wrong_refill_pair");
        return transfer(player, gun, tier, true);
    }

    public static InteractionResultHolder<ItemStack> transfer(Player player, ItemStack gun, PortalGunTier tier, boolean fillingGun) {
        if (!(player instanceof ServerPlayer serverPlayer)) return InteractionResultHolder.success(player.getMainHandItem());
        InteractionHand hand = fillingGun ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
        ItemStack source = player.getItemInHand(hand);
        var fluid = switch (tier) {
            case PROTOTYPE -> ModItems.BLUE_PORTAL_REAGENT.get();
            case RICK -> ModItems.GREEN_PORTAL_REAGENT.get();
            case EVIL_MORTY -> ModItems.YELLOW_PORTAL_REAGENT.get();
        };
        int bottle = source.is(fluid) ? fluid.contents(source) : 0;
        int balance = PortalGunData.fluid(gun);
        int capacity = tier.defaultFuelCapacity();
        int available = fillingGun ? bottle : balance;
        int room = capacity - (fillingGun ? balance : bottle);
        if (available <= 0 || room <= 0)
            return fail(player, available <= 0 ? "fluid_source_empty" : "fluid_receiver_full");
        int transferable = Math.min(available, room);
        int moved = player.isShiftKeyDown() ? transferable : Math.min(
                cn.zzydd.mcmod.rick_technology.config.GearSettings.effective(serverPlayer).transferUses(), transferable);
        int signed = fillingGun ? moved : -moved;
        int nextBottle = bottle - signed;
        ItemStack changed = nextBottle == 0 ? new ItemStack(Items.GLASS_BOTTLE)
                : source.is(fluid) ? source.copyWithCount(1) : new ItemStack(fluid);
        if (nextBottle != 0) changed.getOrCreateTag().putInt(CONTENTS, nextBottle);

        // Reserve space for the untouched bottles before writing either account. Keep the
        // freshly changed bottle in the working hand for the next click.
        int rest = source.getCount() - 1;
        var inventory = player.getInventory();
        int space = 0;
        for (ItemStack slot : inventory.items) {
            if (slot != source) space += roomFor(source, slot);
        }
        if (space < rest) return fail(player, "fluid_inventory_full");
        for (int i = 0; i < inventory.items.size() && rest > 0; i++) {
            ItemStack slot = inventory.items.get(i);
            if (slot == source) continue;
            int added = Math.min(rest, roomFor(source, slot));
            if (added == 0) continue;
            if (slot.isEmpty()) inventory.items.set(i, source.copyWithCount(added));
            else slot.grow(added);
            rest -= added;
        }
        player.setItemInHand(hand, changed);
        PortalGunData.setFluid(gun, balance + signed, tier);
        inventory.setChanged();
        MinecraftForge.EVENT_BUS.post(new PortalFluidTransferEvent(serverPlayer, gun, signed, balance + signed));
        player.displayClientMessage(Component.translatable("message.rick_technology.fluid_transferred", moved, balance + signed, nextBottle), true);
        player.level().playSound(null, player.blockPosition(), SoundEvents.BOTTLE_FILL, SoundSource.PLAYERS, 1, 1);
        return InteractionResultHolder.consume(player.getMainHandItem());
    }

    private static int roomFor(ItemStack source, ItemStack slot) {
        if (slot.isEmpty()) return source.getMaxStackSize();
        return ItemStack.isSameItemSameTags(source, slot) ? Math.max(0, slot.getMaxStackSize() - slot.getCount()) : 0;
    }

    private static InteractionResultHolder<ItemStack> fail(Player player, String reason) {
        if (!player.level().isClientSide) player.displayClientMessage(Component.translatable("message.rick_technology." + reason), true);
        return InteractionResultHolder.fail(player.getMainHandItem());
    }
}
