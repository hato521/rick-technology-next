package cn.zzydd.mcmod.rick_technology.item;

import cn.zzydd.mcmod.rick_technology.Diagnostics;
import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import cn.zzydd.mcmod.rick_technology.api.PortalFluidTransferEvent;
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
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.List;

@Mod.EventBusSubscriber(modid = RickPortalTechnology.MOD_ID)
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

    // ServerPlayerGameMode.useItem restores the original creative stack count after Item.use.
    // That duplicates the working bottle or undoes the decrement when it was stowed.
    // Let earlier Forge vetoes stand, then settle only this pair once, before that restoration.
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onCreativeFill(PlayerInteractEvent.RightClickItem event) {
        if (event.getHand() != InteractionHand.MAIN_HAND || !(event.getEntity() instanceof ServerPlayer player)
                || !player.gameMode.isCreative()) return;
        ItemStack bottles = player.getMainHandItem();
        ItemStack gun = player.getOffhandItem();
        if (bottles.getCount() <= 1 || !(bottles.getItem() instanceof PortalFluidItem fluid)
                || !(gun.getItem() instanceof PortalGunItem item) || item.tier() != fluid.tier) return;
        event.setCancellationResult(transfer(player, gun, fluid.tier, true).getResult());
        event.setCanceled(true);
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

        // Prefer keeping the working bottle in hand for the next click. Only a failed
        // reservation can switch to storing the result and leaving the other bottles in hand.
        var inventory = player.getInventory();
        boolean keepInHand = storeBottles(inventory.items, source, source.getCount() - 1);
        if (keepInHand) {
            player.setItemInHand(hand, changed);
        } else {
            if (!storeBottles(inventory.items, changed, 1)) return fail(player, "fluid_inventory_full");
            source.shrink(1);
        }
        PortalGunData.setFluid(gun, balance + signed, tier);
        inventory.setChanged();
        MinecraftForge.EVENT_BUS.post(new PortalFluidTransferEvent(serverPlayer, gun, signed, balance + signed));
        String message = "message.rick_technology.fluid_transferred";
        if (!keepInHand) {
            message = nextBottle == 0 ? "message.rick_technology.empty_bottle_stored" : "message.rick_technology.fluid_stored";
            if (Diagnostics.isDetailed())
                Diagnostics.debug("FLUID_BOTTLE_STORED owner={} hand={} uses={}", player.getUUID(), hand, nextBottle);
        }
        player.displayClientMessage(Component.translatable(message, moved, balance + signed, nextBottle), true);
        player.level().playSound(null, player.blockPosition(), SoundEvents.BOTTLE_FILL, SoundSource.PLAYERS, 1, 1);
        return InteractionResultHolder.consume(player.getMainHandItem());
    }

    // Check the whole batch before writing anything. Never count the source stack as
    // its own destination. A changed bottle always differs in item or recorded uses.
    private static boolean storeBottles(List<ItemStack> slots, ItemStack bottles, int count) {
        if (count == 0) return true;
        int missing = count;
        for (ItemStack slot : slots) {
            if (slot == bottles) continue;
            missing -= roomFor(bottles, slot);
            if (missing <= 0) break;
        }
        if (missing > 0) return false;
        for (int i = 0; i < slots.size() && count > 0; i++) {
            ItemStack slot = slots.get(i);
            if (slot == bottles) continue;
            int added = Math.min(count, roomFor(bottles, slot));
            if (added == 0) continue;
            if (slot.isEmpty()) slots.set(i, bottles.copyWithCount(added));
            else slot.grow(added);
            count -= added;
        }
        return true;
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
