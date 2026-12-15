package cn.zzydd.mcmod.rick_technology.mixin;

import net.minecraft.client.renderer.LightTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = LightTexture.class, remap = false)
public interface PeekLightAccess {
    @Accessor("f_109873_") void rick$needsUpdate(boolean dirty);
}
