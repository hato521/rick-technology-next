package cn.zzydd.mcmod.rick_technology.waypoint;

import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem;
import cn.zzydd.mcmod.rick_technology.menu.PortalGunMenu;
import cn.zzydd.mcmod.rick_technology.network.NoteSession;
import cn.zzydd.mcmod.rick_technology.registry.ModItems;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** 只拦截站立持枪读取有纸条的原版框。潜行保留主附属的绑定，空手旋转仍由原版负责。 */
@Mod.EventBusSubscriber(modid=RickPortalTechnology.MOD_ID)
public final class NoteFrames {
    @SubscribeEvent(priority=EventPriority.LOW)
    public static void interact(PlayerInteractEvent.EntityInteract e) { open(e,e.getTarget()); }

    @SubscribeEvent(priority=EventPriority.LOW)
    public static void specific(PlayerInteractEvent.EntityInteractSpecific e) { open(e,e.getTarget()); }

    private static void open(PlayerInteractEvent event, Entity target) {
        if (!(target instanceof ItemFrame frame) || event.getHand() != InteractionHand.MAIN_HAND
                || event.getEntity().isShiftKeyDown() || !(event.getItemStack().getItem() instanceof PortalGunItem)
                || !frame.getItem().is(ModItems.WAYPOINT_NOTE.get())) return;
        boolean client = target.level().isClientSide;
        event.setCancellationResult(InteractionResult.sidedSuccess(client));
        event.setCanceled(true);
        // 两种交互在两端消费同一动作。已有菜单时不再开启，避免副手跟进及重复开窗。
        if (event.getEntity() instanceof ServerPlayer player && player.containerMenu == player.inventoryMenu
                && reachable(player,frame)) {
            PortalGunMenu.open(player,InteractionHand.MAIN_HAND);
            NoteSession.read(player,frame);
        }
    }

    public static boolean reachable(ServerPlayer player, ItemFrame frame) {
        return frame.isAlive() && frame.level() == player.level() && !player.isSpectator()
                && ((net.minecraftforge.common.extensions.IForgePlayer)player).canReach(frame,0)
                && player.hasLineOfSight(frame);
    }
    private NoteFrames() {}
}
