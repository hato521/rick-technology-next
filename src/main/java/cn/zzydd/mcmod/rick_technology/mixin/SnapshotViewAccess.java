package cn.zzydd.mcmod.rick_technology.mixin;

import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.ChunkRenderDispatcher;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Read only the existing mesh slot. No chunk or world is created by this lookup. */
@Mixin(value = ViewArea.class, remap = false)
public interface SnapshotViewAccess {
    @Invoker("m_110866_") ChunkRenderDispatcher.RenderChunk rick$photoSection(BlockPos pos);
}
