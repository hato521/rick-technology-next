package cn.zzydd.mcmod.rick_technology.mixin;

import com.mojang.blaze3d.vertex.VertexBuffer;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.culling.Frustum;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = LevelRenderer.class, remap = false)
public interface PeekLevelRendererAccess {
    @Invoker("m_194338_") void rick$setupTerrain(Camera camera, Frustum frustum, boolean captured, boolean spectator);
    @Invoker("m_194370_") void rick$compileTerrain(Camera camera);
    @Accessor("f_109471_") VertexBuffer rick$stars();
    @Accessor("f_109472_") VertexBuffer rick$sky();
    @Accessor("f_109473_") VertexBuffer rick$dark();
    @Accessor("f_109475_") VertexBuffer rick$clouds();
}
