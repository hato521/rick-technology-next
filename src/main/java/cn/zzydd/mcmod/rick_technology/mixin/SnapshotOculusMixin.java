package cn.zzydd.mcmod.rick_technology.mixin;

import cn.zzydd.mcmod.rick_technology.client.snapshot.SceneCapture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Oculus 1.8.0 binds the shader pack's terrain attachments even outside its regular world draw.
 * Keep the program and its framebuffer together on Embeddium's default path for photos only. */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.compat.sodium.impl.shader_overrides.IrisChunkProgramOverrides", remap = false)
abstract class SnapshotOculusMixin {
    @Inject(method = {"getProgramOverride", "getSodiumTerrainPipeline"}, at = @At("HEAD"),
            cancellable = true, require = 0)
    private void rick$photoTerrain(CallbackInfoReturnable<Object> callback) {
        if (SceneCapture.drawing()) callback.setReturnValue(null);
    }
}
