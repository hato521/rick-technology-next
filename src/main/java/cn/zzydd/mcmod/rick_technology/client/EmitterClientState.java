package cn.zzydd.mcmod.rick_technology.client;

import cn.zzydd.mcmod.rick_technology.client.screen.SubAetherEmitterScreen;
import cn.zzydd.mcmod.rick_technology.menu.AetherCrystalGeneratorMenu;
import cn.zzydd.mcmod.rick_technology.menu.SubAetherEmitterMenu;
import cn.zzydd.mcmod.rick_technology.network.EmitterSettingsAppliedPayload;
import cn.zzydd.mcmod.rick_technology.network.MenuOpenDataPayload;
import net.minecraft.client.Minecraft;

public final class EmitterClientState {
    public static void receive(EmitterSettingsAppliedPayload payload) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen instanceof SubAetherEmitterScreen screen
                && screen.getMenu().pos().equals(payload.pos())) {
            screen.acceptServerSettings(payload.radius(), payload.redstoneMode());
        }
    }

    public static void receiveMenuOpen(MenuOpenDataPayload payload) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null) return;
        if (minecraft.player.containerMenu instanceof SubAetherEmitterMenu emitter) {
            emitter.setClientOpenData(payload.pos(), payload.tier(), payload.radius(), payload.redstoneMode());
            // The screen's radius input was initialised from the menu before the
            // server data arrived; refresh it so the value is not stuck at 0.
            if (minecraft.screen instanceof SubAetherEmitterScreen screen
                    && screen.getMenu() == emitter) {
                screen.acceptServerSettings(payload.radius(), payload.redstoneMode());
            }
        } else if (minecraft.player.containerMenu instanceof AetherCrystalGeneratorMenu generator) {
            generator.setClientPos(payload.pos());
        }
    }

    private EmitterClientState() {
    }
}
