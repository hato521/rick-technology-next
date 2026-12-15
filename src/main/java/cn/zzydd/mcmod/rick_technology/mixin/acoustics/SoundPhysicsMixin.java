package cn.zzydd.mcmod.rick_technology.mixin.acoustics;

import cn.zzydd.mcmod.rick_technology.client.peek.PortalAcoustics;
import com.sonicether.soundphysics.SoundPhysics;
import com.sonicether.soundphysics.world.ClientLevelProxy;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = SoundPhysics.class, remap = false)
abstract class SoundPhysicsMixin {
    @Shadow private static Vec3 evaluateEnvironment(int id, double x, double y, double z,
            SoundSource category, ResourceLocation sound, boolean auxOnly) { throw new AssertionError(); }

    @Redirect(method = "processSound(IDDDLnet/minecraft/sounds/SoundSource;Lnet/minecraft/resources/ResourceLocation;Z)Lnet/minecraft/world/phys/Vec3;",
            at = @At(value = "INVOKE", target = "Lcom/sonicether/soundphysics/SoundPhysics;evaluateEnvironment(IDDDLnet/minecraft/sounds/SoundSource;Lnet/minecraft/resources/ResourceLocation;Z)Lnet/minecraft/world/phys/Vec3;"))
    private static Vec3 rick$evaluate(int id, double x, double y, double z, SoundSource category, ResourceLocation sound, boolean auxOnly) {
        var frame = PortalAcoustics.begin(new Vec3(x, y, z), sound);
        if (frame == null) {
            // Same OpenAL filter reset as Sound Physics' own distance/initialization fallback. Channel.play continues.
            SoundPhysics.setDefaultEnvironment(id, auxOnly);
            return null;
        }
        var scope = PortalAcoustics.EVALUATION;
        var previous = scope.get();
        scope.set(frame);
        try { return evaluateEnvironment(id, x, y, z, category, sound, auxOnly); }
        finally {
            if (previous == null) scope.remove();
            else scope.set(previous);
        }
    }

    @Inject(method = "getLevelProxy", at = @At("HEAD"), cancellable = true)
    private static void rick$pinnedClone(CallbackInfoReturnable<ClientLevelProxy> ci) {
        var frame = PortalAcoustics.EVALUATION.get();
        if (frame != null) ci.setReturnValue(frame.cloneLevel());
    }

    @Redirect(method = "evaluateEnvironment", at = @At(value = "FIELD", target = "Lnet/minecraft/client/Minecraft;f_91073_:Lnet/minecraft/client/multiplayer/ClientLevel;"))
    private static ClientLevel rick$level(Minecraft mc) { return PortalAcoustics.EVALUATION.get().listener().level(); }

    @Redirect(method = "evaluateEnvironment", at = @At(value = "FIELD", target = "Lnet/minecraft/client/Minecraft;f_91074_:Lnet/minecraft/client/player/LocalPlayer;"))
    private static LocalPlayer rick$player(Minecraft mc) { return PortalAcoustics.EVALUATION.get().listener().player(); }

    @Redirect(method = "evaluateEnvironment", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;m_20182_()Lnet/minecraft/world/phys/Vec3;"))
    private static Vec3 rick$distanceOrigin(LocalPlayer player) { return PortalAcoustics.EVALUATION.get().listener().eye(); }

    @Redirect(method = "evaluateEnvironment", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;m_90583_()Lnet/minecraft/world/phys/Vec3;"))
    private static Vec3 rick$rayEnd(Camera camera) { return PortalAcoustics.EVALUATION.get().listener().eye(); }

    @Redirect(method = "evaluateEnvironment", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;m_5842_()Z"))
    private static boolean rick$inWater(LocalPlayer player) { return PortalAcoustics.EVALUATION.get().listener().underwater(); }
}
