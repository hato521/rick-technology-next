package cn.zzydd.mcmod.rick_technology.mixin;

import cn.zzydd.mcmod.rick_technology.client.peek.PortalPeekClient;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = LevelRenderer.class, remap = false)
abstract class PeekVanillaLevelRendererMixin {
    // Vanilla normally centres the chunk mesh cache on the LocalPlayer, including in F5.
    @Redirect(method = "m_194338_", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;m_20185_()D"))
    private double rick$cameraX(LocalPlayer player) {
        var eye = PortalPeekClient.renderEye();
        return eye == null ? player.getX() : eye.x;
    }

    @Redirect(method = "m_194338_", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;m_20186_()D"))
    private double rick$cameraY(LocalPlayer player) {
        var eye = PortalPeekClient.renderEye();
        return eye == null ? player.getY() : eye.y;
    }

    @Redirect(method = "m_194338_", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;m_20189_()D"))
    private double rick$cameraZ(LocalPlayer player) {
        var eye = PortalPeekClient.renderEye();
        return eye == null ? player.getZ() : eye.z;
    }
}
