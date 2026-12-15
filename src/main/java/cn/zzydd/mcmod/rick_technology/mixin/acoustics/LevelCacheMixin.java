package cn.zzydd.mcmod.rick_technology.mixin.acoustics;

import cn.zzydd.mcmod.rick_technology.client.peek.PortalAcoustics;
import cn.zzydd.mcmod.rick_technology.client.peek.PortalPeekClient;
import com.sonicether.soundphysics.utils.LevelAccessUtils;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = LevelAccessUtils.class, remap = false)
abstract class LevelCacheMixin {
    @Inject(method = "levelOriginFromPlayer", at = @At("HEAD"), cancellable = true)
    private static void rick$exitOrigin(CallbackInfoReturnable<BlockPos> ci) {
        Vec3 eye = PortalPeekClient.detachedSoundOrigin();
        if (eye != null) ci.setReturnValue(BlockPos.containing(eye));
    }

    @Inject(method = "onUnloadLevel", at = @At("HEAD"))
    private static void rick$forgetListener(ClientLevel level, CallbackInfo ci) {
        PortalAcoustics.unload(level);
    }
}
