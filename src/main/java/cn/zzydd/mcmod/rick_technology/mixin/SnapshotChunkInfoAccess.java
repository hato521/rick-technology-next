package cn.zzydd.mcmod.rick_technology.mixin;

import net.minecraft.client.renderer.chunk.ChunkRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The photo checks the exact list consumed by LevelRenderer.renderChunkLayer. */
@Mixin(targets = "net.minecraft.client.renderer.LevelRenderer$RenderChunkInfo", remap = false)
public interface SnapshotChunkInfoAccess {
    @Accessor("f_109839_") ChunkRenderDispatcher.RenderChunk rick$photoMesh();
}
