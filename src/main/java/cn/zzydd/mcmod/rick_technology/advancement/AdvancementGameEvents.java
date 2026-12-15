package cn.zzydd.mcmod.rick_technology.advancement;

import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import cn.zzydd.mcmod.rick_technology.registry.ModItems;
import cn.zzydd.mcmod.rick_technology.registry.ModBlocks;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = RickPortalTechnology.MOD_ID)
public final class AdvancementGameEvents {
    @SubscribeEvent
    public static void onBlockPlaced(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (event.getPlacedBlock().is(ModBlocks.SUB_AETHER_EMITTER.get())) {
            ModAdvancements.grant(player, ModAdvancements.SUB_AETHER_INTERFERENCE);
        } else if (event.getPlacedBlock().is(ModBlocks.SUPER_AETHER_EMITTER.get())) {
            ModAdvancements.grant(player, ModAdvancements.SUPER_AETHER_INTERFERENCE);
        }
    }

    @SubscribeEvent
    public static void onItemCrafted(PlayerEvent.ItemCraftedEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        ItemStack crafted = event.getCrafting();
        if (crafted.is(ModItems.AETHER.get())) {
            ModAdvancements.grant(player, ModAdvancements.POWER_OF_AETHER);
        } else if (crafted.is(ModItems.SPACE_STABILIZER.get())) {
            ModAdvancements.grant(player, ModAdvancements.POWER_OF_SPACE);
        } else if (crafted.is(ModItems.PORTAL_CORE.get())) {
            ModAdvancements.grant(player, ModAdvancements.TELEPORTATION_BASICS);
        } else if (crafted.is(ModItems.PROTOTYPE_PORTAL_GUN.get())) {
            ModAdvancements.grant(player, ModAdvancements.MASTER_SPACE);
        } else if (crafted.is(ModItems.RICK_PORTAL_GUN.get())) {
            ModAdvancements.grant(player, ModAdvancements.MASTER_DIMENSIONS);
        } else if (crafted.is(ModItems.EVIL_MORTY_PORTAL_GUN.get())) {
            ModAdvancements.grant(player, ModAdvancements.CENTRAL_FINITE_CURVE);
        }
    }

    private AdvancementGameEvents() {
    }
}
