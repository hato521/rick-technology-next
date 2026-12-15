package cn.zzydd.mcmod.rick_technology.client;

import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import cn.zzydd.mcmod.rick_technology.config.PortalVisualConfig;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem;
import cn.zzydd.mcmod.rick_technology.network.ClosePortalPayload;
import cn.zzydd.mcmod.rick_technology.network.FirePortalPayload;
import cn.zzydd.mcmod.rick_technology.network.ModNetworking;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.world.InteractionHand;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

@Mod.EventBusSubscriber(modid = RickPortalTechnology.MOD_ID, value = Dist.CLIENT)
public final class ClientGameEvents {
    public static final KeyMapping CLOSE_PORTALS = new KeyMapping(
            "key.rick_technology.close_portals", InputConstants.Type.KEYSYM,
            org.lwjgl.glfw.GLFW.GLFW_KEY_X, "key.categories.rick_technology");
    public static final KeyMapping RANDOM_PORTAL_TARGET = new KeyMapping(
            "key.rick_technology.random_portal_target", InputConstants.Type.KEYSYM,
            org.lwjgl.glfw.GLFW.GLFW_KEY_R, "key.categories.rick_technology");
    public static final KeyMapping CONFIRM_PORTAL_TARGET = new KeyMapping(
            "key.rick_technology.confirm_portal_target", InputConstants.Type.KEYSYM,
            org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER, "key.categories.rick_technology");

    private static boolean closeDown;
    private static boolean nativeCloseEdge;
    private static ClientPacketListener holdingClose;

    @SubscribeEvent
    public static void onInteractionKey(InputEvent.InteractionKeyMappingTriggered event) {
        var player = Minecraft.getInstance().player;
        if (!event.isAttack() || player == null || !(player.getMainHandItem().getItem() instanceof PortalGunItem)) return;
        event.setCanceled(true);
        event.setSwingHand(true);
        ModNetworking.channel().sendToServer(new FirePortalPayload(InteractionHand.MAIN_HAND));
    }

    @SubscribeEvent
    public static void onCloseKey(InputEvent.Key event) {
        if (CLOSE_PORTALS.matches(event.getKey(), event.getScanCode())) onCloseEdge(event.getAction());
    }

    @SubscribeEvent
    public static void onCloseMouse(InputEvent.MouseButton.Post event) {
        if (CLOSE_PORTALS.matchesMouse(event.getButton())) onCloseEdge(event.getAction());
    }

    private static void onCloseEdge(int action) {
        var mc = Minecraft.getInstance();
        var connection = mc.getConnection();
        if (action == GLFW.GLFW_RELEASE) {
            if (holdingClose != null && holdingClose == connection) releaseClose();
            holdingClose = null;
            closeDown = false;
            nativeCloseEdge = true;
        } else if (action == GLFW.GLFW_PRESS && canClose(mc, connection)) {
            if (!closeDown) pressClose(mc, connection, true);
            closeDown = true;
            nativeCloseEdge = true;
        }
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        ClientPacketListener connection = mc.getConnection();
        boolean enabled = canClose(mc, connection);
        boolean down = enabled && CLOSE_PORTALS.isDown();
        boolean pressed = false;
        while (CLOSE_PORTALS.consumeClick()) pressed = true;
        if (holdingClose != null && (!down || holdingClose != connection)) {
            if (holdingClose == connection) releaseClose();
            holdingClose = null;
        }
        // Native edges are processed even when a release and press fall in the same client tick.
        // Preserve synthetic KeyMapping clicks used by established client integrations.
        if (!nativeCloseEdge && enabled && pressed && !closeDown) pressClose(mc, connection, down);
        nativeCloseEdge = false;
        closeDown = down;
    }

    private static boolean canClose(Minecraft mc, ClientPacketListener connection) {
        return connection != null && mc.player != null && mc.screen == null && mc.isWindowActive();
    }

    private static void pressClose(Minecraft mc, ClientPacketListener connection, boolean down) {
        if (PortalVisualConfig.closeGesture() == PortalVisualConfig.CloseGesture.TAP) {
            OwnedPortalSelection.close(mc, ClosePortalPayload.Action.TAP);
        } else if (OwnedPortalSelection.close(mc, ClosePortalPayload.Action.HOLD)) {
            if (down) holdingClose = connection;
            else releaseClose();
        }
    }

    private static void releaseClose() {
        ModNetworking.channel().sendToServer(new ClosePortalPayload(null, false, ClosePortalPayload.Action.RELEASE));
    }

    private ClientGameEvents() {
    }
}
