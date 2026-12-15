package cn.zzydd.mcmod.rick_technology.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = Minecraft.class, remap = false)
public interface PeekClientWorldAccess {
    @Mutable @Accessor("f_91060_") void rick$renderer(LevelRenderer renderer);
}
