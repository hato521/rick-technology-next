package cn.zzydd.mcmod.rick_technology.block;

import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import cn.zzydd.mcmod.rick_technology.registry.ModBlocks;
import net.minecraft.world.item.TieredItem;
import net.minecraft.world.item.Tiers;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Forge 1.20.1 has no incorrect_for_diamond_tool tag (that arrived with the
 * 1.20.5 tool-tier rework). The original rule "diamond picks cannot harvest
 * super-aether ore, netherite can" is enforced here: the vanilla needs_diamond
 * tool check would admit diamond, so HarvestCheck narrows the decision to
 * netherite tier and above.
 */
@Mod.EventBusSubscriber(modid = RickPortalTechnology.MOD_ID)
public final class OreHarvestEvents {
    @SubscribeEvent
    public static void onHarvestCheck(PlayerEvent.HarvestCheck event) {
        if (!event.getTargetBlock().is(ModBlocks.SUPER_AETHER_ORE.get())) return;
        boolean netheriteOrBetter = event.getEntity().getMainHandItem().getItem() instanceof TieredItem tiered
                && tiered.getTier().getLevel() >= Tiers.NETHERITE.getLevel();
        event.setCanHarvest(netheriteOrBetter);
    }

    private OreHarvestEvents() {
    }
}
