package cn.zzydd.mcmod.rick_technology.mixin;

import cn.zzydd.mcmod.rick_technology.client.PortalTransitClient;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(value = EntityRenderDispatcher.class, remap = false)
public abstract class PortalTransitRenderMixin {
    // A separate pose confines scaling to the model draw, including items and performance actors.
    // The dispatcher retains its original stack for shadows, bounds and subsequent renderers.
    @ModifyArg(method = "m_114384_(Lnet/minecraft/world/entity/Entity;DDDFFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/entity/EntityRenderer;m_7392_(Lnet/minecraft/world/entity/Entity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
                    remap = false), index = 3, require = 1, allow = 1, remap = false)
    private PoseStack rickTechnology$portalElasticity(Entity entity, float yaw, float partial,
                                                     PoseStack original, MultiBufferSource buffers, int light) {
        float stretch = PortalTransitClient.elasticity(entity, partial);
        if (stretch == 0) return original;
        PoseStack pose = new PoseStack();
        pose.last().pose().set(original.last().pose());
        pose.last().normal().set(original.last().normal());
        float pivot = entity.getBbHeight() * .5F;
        pose.translate(0, pivot, 0);
        float sideways = 1 - stretch * .62F;
        pose.scale(sideways, 1 + stretch, sideways);
        pose.translate(0, -pivot, 0);
        return pose;
    }
}
