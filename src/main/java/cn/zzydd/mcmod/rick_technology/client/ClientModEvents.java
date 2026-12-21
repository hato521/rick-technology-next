package cn.zzydd.mcmod.rick_technology.client;

import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import cn.zzydd.mcmod.rick_technology.client.screen.PortalGunScreen;
import cn.zzydd.mcmod.rick_technology.client.screen.GunCabinetScreen;
import cn.zzydd.mcmod.rick_technology.client.render.GunCabinetRenderer;
import cn.zzydd.mcmod.rick_technology.registry.ModBlockEntities;
import cn.zzydd.mcmod.rick_technology.client.screen.SubAetherEmitterScreen;
import cn.zzydd.mcmod.rick_technology.client.screen.AetherCrystalGeneratorScreen;
import cn.zzydd.mcmod.rick_technology.registry.ModMenus;
import cn.zzydd.mcmod.rick_technology.registry.ModEntities;
import cn.zzydd.mcmod.rick_technology.client.render.PortalRenderer;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

@Mod.EventBusSubscriber(modid = RickPortalTechnology.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class ClientModEvents {
    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            MenuScreens.register(ModMenus.PORTAL_GUN.get(), PortalGunScreen::new);
            MenuScreens.register(ModMenus.GUN_CABINET.get(), GunCabinetScreen::new);
            MenuScreens.register(ModMenus.CABINET_STORAGE.get(), cn.zzydd.mcmod.rick_technology.client.screen.CabinetStorageScreen::new);
            MenuScreens.register(ModMenus.SUB_AETHER_EMITTER.get(), SubAetherEmitterScreen::new);
            MenuScreens.register(ModMenus.AETHER_CRYSTAL_GENERATOR.get(), AetherCrystalGeneratorScreen::new);
        });
    }

    @SubscribeEvent
    public static void reloadHeadMaterials(net.minecraftforge.client.event.RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((net.minecraft.server.packs.resources.ResourceManagerReloadListener)
                resources -> cn.zzydd.mcmod.rick_technology.client.render.PortalHeadContact.reloadMaterials());
    }

    @SubscribeEvent
    public static void registerEntityRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(ModEntities.PORTAL.get(), PortalRenderer::new);
        event.registerBlockEntityRenderer(ModBlockEntities.GUN_CABINET.get(), GunCabinetRenderer::new);
        event.registerEntityRenderer(ModEntities.PEEK_HEAD.get(), cn.zzydd.mcmod.rick_technology.client.peek.PeekHeadRenderer::new);
    }

    @SubscribeEvent
    public static void registerKeyMappings(RegisterKeyMappingsEvent event) {
        event.register(ClientGameEvents.CLOSE_PORTALS);
        event.register(ClientGameEvents.RANDOM_PORTAL_TARGET);
        event.register(ClientGameEvents.CONFIRM_PORTAL_TARGET);
    }

    private ClientModEvents() {
    }
}
