package cn.zzydd.mcmod.rick_technology.item.gun;

import cn.zzydd.mcmod.rick_technology.menu.PortalGunMenu;
import cn.zzydd.mcmod.rick_technology.util.EnergyFormat;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.List;

public final class PortalGunItem extends Item {
    private final PortalGunTier tier;

    public PortalGunItem(PortalGunTier tier, Properties properties) {
        super(properties);
        this.tier = tier;
    }

    public PortalGunTier tier() {
        return tier;
    }

    @Override public boolean shouldCauseReequipAnimation(ItemStack before,ItemStack after,boolean slotChanged){
        if(tier!=PortalGunTier.PROTOTYPE && !slotChanged && before!=after && before.getItem()==after.getItem()
                && before.getCount()==after.getCount() && ordinaryOnlyChanged(before,after))return false;
        return super.shouldCauseReequipAnimation(before,after,slotChanged);
    }
    private static boolean ordinaryOnlyChanged(ItemStack before,ItemStack after){
        var a=before.getTag();var b=after.getTag();
        if(a==null||b==null)return false;
        String fluid=cn.zzydd.mcmod.rick_technology.util.NbtKeys.GUN_PORTAL_FLUID;
        if(a.getInt(fluid)==b.getInt(fluid))return false;
        // An event-driven display snapshot is still the equipped gun. Preserve other mods' re-equip semantics.
        for(String key:a.getAllKeys())if(!key.equals(fluid)&&!key.equals("rick_technology:fluid_credit")&&
                !java.util.Objects.equals(a.get(key),b.get(key)))return false;
        for(String key:b.getAllKeys())if(!key.equals(fluid)&&!key.equals("rick_technology:fluid_credit")&&!a.contains(key))return false;
        return true;
    }

    @Override
    public void initializeClient(java.util.function.Consumer<net.minecraftforge.client.extensions.common.IClientItemExtensions> consumer) {
        // Forge initializes this while Item's constructor is running, before this.tier is assigned.
        // Only the baked green/yellow shells request the custom renderer.
        consumer.accept(cn.zzydd.mcmod.rick_technology.client.gun.GunItemRenderer.extension());
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand usedHand) {
        ItemStack stack = player.getItemInHand(usedHand);
        if (usedHand == InteractionHand.OFF_HAND) {
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }
        if (cn.zzydd.mcmod.rick_technology.item.PortalFluidItem.acceptsBottle(player.getOffhandItem(), tier))
            return cn.zzydd.mcmod.rick_technology.item.PortalFluidItem.transfer(player, stack, tier, false);
        if (!level.isClientSide && player instanceof ServerPlayer serverPlayer) {
            PortalGunMenu.open(serverPlayer, usedHand);
            if (!player.isShiftKeyDown() && player.getOffhandItem().is(
                    cn.zzydd.mcmod.rick_technology.registry.ModItems.WAYPOINT_NOTE.get()))
                cn.zzydd.mcmod.rick_technology.network.NoteSession.read(serverPlayer,null);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltipComponents,
                                TooltipFlag tooltipFlag) {
        String tooltipKey = "item.rick_technology." + tier.itemId() + ".tooltip.";
        // Forge 1.20.1 translatable templates are split into independent fragments at every
        // %s, and section-sign styles do not cross fragment boundaries. The colour therefore
        // has to live inside each argument string, not in the template before the %s.
        String usesColour = tier == PortalGunTier.EVIL_MORTY ? "§6" : "§b";
        tooltipComponents.add(Component.translatable(
                "tooltip.rick_technology.energy",
                "§a" + EnergyFormat.compact(PortalGunData.energy(stack)),
                "§a" + EnergyFormat.compact(tier.defaultEnergyCapacity())));
        tooltipComponents.add(Component.translatable(
                "tooltip.rick_technology.portal_uses." + tier.itemId(),
                usesColour + PortalGunData.fluid(stack),
                usesColour + tier.defaultFuelCapacity()));

        tooltipComponents.add(Component.translatable(tooltipKey + "profile"));
        tooltipComponents.add(Component.translatable(tooltipKey + "status"));
        if (tier == PortalGunTier.PROTOTYPE) {
            tooltipComponents.add(Component.translatable(tooltipKey + "range",
                    "§7" + tier.defaultMaxRange()));
            tooltipComponents.add(Component.translatable(tooltipKey + "overload"));
        }
    }
}
