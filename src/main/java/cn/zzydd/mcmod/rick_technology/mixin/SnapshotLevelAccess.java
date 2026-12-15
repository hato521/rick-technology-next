package cn.zzydd.mcmod.rick_technology.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.entity.Entity;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Layer draws only. A photo must not start a second world frame or shader-pack pass. */
@Mixin(value = LevelRenderer.class, remap = false)
public interface SnapshotLevelAccess {
    @Invoker("m_172993_") void rick$photoLayer(RenderType layer, PoseStack pose,
            double x, double y, double z, Matrix4f projection);
    @Invoker("m_109703_") void rick$photoWeather(LightTexture light, float partial, double x, double y, double z);
    @Invoker("m_109517_") void rick$photoEntity(Entity entity, double x, double y, double z,
            float partial, PoseStack pose, MultiBufferSource buffers);
    @Invoker("m_194354_") void rick$photoCull(Frustum frustum);
    @Accessor("f_194297_") ObjectArrayList<Object> rick$photoVisible();
    @Accessor("f_109469_") ViewArea rick$photoArea();
}
