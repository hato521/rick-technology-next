package cn.zzydd.mcmod.rick_technology.mixin;

import cn.zzydd.mcmod.rick_technology.client.peek.PortalPeekClient;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = LevelRenderer.class, remap = false)
abstract class PeekLocalBodyMixin {
    // The hot view keeps the player as camera entity for its effects and fog.
    // Only the world renderer's camera-body cull should treat the remote eye as detached.
    @Redirect(method = "m_109599_", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;m_90594_()Z"))
    private boolean rick$showObservedLocalBody(Camera camera) {
        Minecraft mc = Minecraft.getInstance();
        return camera.isDetached() || mc.player != null && PortalPeekClient.inLocalView()
                && camera.getEntity() == mc.player && mc.player.level() == mc.level;
    }
}
