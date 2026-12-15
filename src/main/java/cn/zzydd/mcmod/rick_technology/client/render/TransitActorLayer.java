package cn.zzydd.mcmod.rick_technology.client.render;

import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import cn.zzydd.mcmod.rick_technology.client.PortalTransitClient;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.RegisterShadersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.io.IOException;
import java.util.function.Function;

@Mod.EventBusSubscriber(modid=RickPortalTechnology.MOD_ID, bus=Mod.EventBusSubscriber.Bus.MOD, value=Dist.CLIENT)
public final class TransitActorLayer<T extends LivingEntity, M extends EntityModel<T>> extends RenderLayer<T,M> {
    private static ShaderInstance shader;
    public TransitActorLayer(RenderLayerParent<T,M> parent) { super(parent); }

    @SubscribeEvent public static void load(RegisterShadersEvent event) throws IOException {
        event.registerShader(new ShaderInstance(event.getResourceProvider(),"rick_technology:transit_actor",
                DefaultVertexFormat.NEW_ENTITY), value -> shader = value);
    }

    @SubscribeEvent public static void players(EntityRenderersEvent.AddLayers event) {
        for (String skin : event.getSkins()) {
            net.minecraft.client.renderer.entity.player.PlayerRenderer renderer = event.getSkin(skin);
            add(renderer);
        }
    }

    private static <T extends LivingEntity, M extends EntityModel<T>> void add(
            net.minecraft.client.renderer.entity.LivingEntityRenderer<T,M> renderer) {
        if (renderer != null) renderer.addLayer(new TransitActorLayer<>(renderer));
    }

    @Override public void render(PoseStack poses, MultiBufferSource buffers, int light, T entity,
                                 float limb, float speed, float partial, float age, float yaw, float pitch) {
        renderModel(entity,getParentModel(),getTextureLocation(entity),poses,buffers,partial,1);
    }

    /** Uses the animated model passed by non-living performance renderers as well as ordinary render layers. */
    public static void renderModel(Entity entity, EntityModel<?> model, ResourceLocation skin, PoseStack poses,
                                   MultiBufferSource buffers, float partial, float opacity) {
        var effect = PortalTransitClient.forActor(entity);
        if (effect == null || shader == null || opacity <= 0) return;
        float strength = Math.min(1F, effect.envelope(partial)*opacity);
        if (strength <= .005F) return;
        float age = effect.age(partial);
        int tint = effect.packet().color();
        // A one-pixel blocky rim follows actual arm, leg and head poses. UV2 selects shell or body in the shader.
        var vertices = buffers.getBuffer(States.TYPES.apply(skin));
        float r = .65F+.35F*((tint>>16)&255)/255F;
        float g = .65F+.35F*((tint>>8)&255)/255F;
        float b = .46F+.54F*(tint&255)/255F;
        model.renderToBuffer(poses,vertices,240,OverlayTexture.NO_OVERLAY,r,g,b,strength);
        float shade = Math.max(0,1-Math.abs(age-5.4F)/3.1F)*strength*.91F;
        if (shade > .01F) model.renderToBuffer(poses,vertices,0,OverlayTexture.NO_OVERLAY,.04F,.045F,.026F,shade);
    }

    private static final class States extends RenderStateShard {
        private States() { super("transit_actor", () -> {}, () -> {}); }
        private static final Function<ResourceLocation,RenderType> TYPES = net.minecraft.Util.memoize(texture ->
                RenderType.create("rick_technology_transit_actor", DefaultVertexFormat.NEW_ENTITY,
                        VertexFormat.Mode.QUADS, 256, false, false, RenderType.CompositeState.builder()
                                .setShaderState(new ShaderStateShard(() -> shader))
                                .setTextureState(new TextureStateShard(texture,false,false))
                                .setTransparencyState(TRANSLUCENT_TRANSPARENCY).setCullState(NO_CULL)
                                .setDepthTestState(LEQUAL_DEPTH_TEST).setWriteMaskState(COLOR_WRITE)
                                .createCompositeState(false)));
    }
}
