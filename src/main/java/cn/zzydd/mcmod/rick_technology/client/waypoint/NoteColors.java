package cn.zzydd.mcmod.rick_technology.client.waypoint;

import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import cn.zzydd.mcmod.rick_technology.item.WaypointNoteItem;
import cn.zzydd.mcmod.rick_technology.registry.ModItems;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterColorHandlersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid=RickPortalTechnology.MOD_ID,bus=Mod.EventBusSubscriber.Bus.MOD,value=Dist.CLIENT)
public final class NoteColors {
    @SubscribeEvent public static void colors(RegisterColorHandlersEvent.Item event) {
        event.register((stack,layer) -> layer == 1 ? WaypointColors.argb(WaypointNoteItem.color(stack)) : -1,
                ModItems.WAYPOINT_NOTE.get());
    }
    private NoteColors() {}
}
