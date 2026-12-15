package cn.zzydd.mcmod.rick_technology.client.peek;

import cn.zzydd.mcmod.rick_technology.entity.PortalPeekHead;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.layers.CustomHeadLayer;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.minecraft.client.model.geom.ModelPart;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.UUID;

public final class PeekHeadRenderer extends LivingEntityRenderer<PortalPeekHead, HumanoidModel<PortalPeekHead>> {
    public PeekHeadRenderer(EntityRendererProvider.Context context) {
        super(context, new UprightHeadModel(context.bakeLayer(ModelLayers.PLAYER)), 0);
        addLayer(new CustomHeadLayer<>(this, context.getModelSet(), context.getItemInHandRenderer()));
        addLayer(new HumanoidArmorLayer<>(this, new HumanoidModel<>(context.bakeLayer(ModelLayers.PLAYER_INNER_ARMOR)),
                new HumanoidModel<>(context.bakeLayer(ModelLayers.PLAYER_OUTER_ARMOR)), context.getModelManager()));
    }

    @Override
    public void render(PortalPeekHead head, float yaw, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
        if (PortalPeekClient.hideLocalHead(head.getOwnerId())) return;
        model.setAllVisible(false);
        model.head.visible = true;
        model.hat.visible = head.showsHat();
        super.render(head, yaw, partial, pose, buffers, light);
    }

    @Override
    public Vec3 getRenderOffset(PortalPeekHead head, float partial) {
        // The vanilla model pivots at the neck, 1.501 blocks above its entity base.
        return new Vec3(0, head.getBbHeight() * .5 - 1.751, 0).add(head.interpolatedHullCorrection(partial));
    }

    @Override
    protected boolean shouldShowName(PortalPeekHead head) {
        return false;
    }

    @Override
    public ResourceLocation getTextureLocation(PortalPeekHead head) {
        return skin(head);
    }

    public static ResourceLocation skin(PortalPeekHead head) {
        UUID owner = head.getOwnerId();
        if (owner == null) return DefaultPlayerSkin.getDefaultSkin();
        var connection = Minecraft.getInstance().getConnection();
        var player = connection == null ? null : connection.getPlayerInfo(owner);
        return player == null ? DefaultPlayerSkin.getDefaultSkin(owner) : player.getSkinLocation();
    }

    private static final class UprightHeadModel extends HumanoidModel<PortalPeekHead> {
        private final Quaternionf orientation = new Quaternionf();
        private final Vector3f center = new Vector3f();

        UprightHeadModel(ModelPart root) {
            super(root);
        }

        @Override
        public void setupAnim(PortalPeekHead entity, float swing, float stride, float age, float yaw, float pitch) {
            super.setupAnim(entity, swing, stride, age, yaw, pitch);
            // Vanilla rotates about the neck. Recenter the cube around the actual
            // proxy hitbox, including when looking straight up or down.
            center.set(0, -4, 0).rotate(orientation.rotationZYX(head.zRot, head.yRot, head.xRot));
            head.setPos(-center.x, -4 - center.y, -center.z);
            hat.copyFrom(head);
        }
    }
}
