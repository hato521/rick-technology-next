package cn.zzydd.mcmod.rick_technology.client.render;

import cn.zzydd.mcmod.rick_technology.block.CabinetPart;
import cn.zzydd.mcmod.rick_technology.block.entity.CabinetView;
import cn.zzydd.mcmod.rick_technology.block.entity.GunCabinetEntity;
import cn.zzydd.mcmod.rick_technology.client.gun.CabinetSample;
import cn.zzydd.mcmod.rick_technology.client.gun.GunItemRenderer;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.world.phys.Vec3;

import static cn.zzydd.mcmod.rick_technology.block.GunCabinetBlock.*;

/** 每排只绘制一次。右柜不重复提交，左柜的剔除范围延伸至右柜。只读取已加载的相邻一格。 */
public final class GunCabinetRenderer implements BlockEntityRenderer<GunCabinetEntity> {
    public GunCabinetRenderer(BlockEntityRendererProvider.Context context) {}

    @Override public int getViewDistance() {return 24;}
    @Override public boolean shouldRender(GunCabinetEntity cabinet,Vec3 eye) {
        var state=cabinet.getBlockState();
        if(state.getValue(PART).x==1)return false;
        var d=eye.subtract(cabinet.getRenderBoundingBox().getCenter());
        var front=state.getValue(FACING);
        return d.lengthSqr()<24*24 && d.x*front.getStepX()+d.z*front.getStepZ()>-.16;
    }

    @Override public void render(GunCabinetEntity cabinet,float partial,PoseStack pose,MultiBufferSource buffers,
                                 int light,int overlay) {
        var state=cabinet.getBlockState();
        var part=state.getValue(PART);
        var level=cabinet.getLevel();
        if(part.x==1 || level==null)return;
        var facing=state.getValue(FACING);
        var top=cabinet.display(0);
        var lower=cabinet.display(1);
        int lamps=LightTexture.pack(Math.max(11,LightTexture.block(light)),LightTexture.sky(light));
        var channel=new GunItemRenderer.BlockDisplay(buffers);
        boolean far=Minecraft.getInstance().gameRenderer.getMainCamera().getPosition()
                .distanceToSqr(cabinet.getRenderBoundingBox().getCenter())>10*10;
        pose.pushPose();
        try {
            pose.translate(.5,0,.5);
            pose.mulPose(Axis.YP.rotationDegrees(-facing.toYRot()));
            if(part.columns==1) {
                display(pose,channel,lamps,top,0,1.40f,.76f,.68f,far);
                display(pose,channel,lamps,lower,0,.575f,.76f,.69f,far);
            } else {
                var pos=cabinet.getBlockPos().relative(facing.getCounterClockWise());
                if(!level.hasChunkAt(pos) || !(level.getBlockEntity(pos) instanceof GunCabinetEntity right)
                        || right.getBlockState().getValue(PART)!=CabinetPart.of(2,part.rows,1,part.y)
                        || right.getBlockState().getValue(FACING)!=facing)return;
                var other=right.display(1);
                display(pose,channel,lamps,top,.5f,1.35f,1.72f,.79f,far);
                if(other==null)display(pose,channel,lamps,lower,.5f,.53f,1.72f,.60f,far);
                else {
                    display(pose,channel,lamps,lower,0,.53f,.76f,.60f,far);
                    display(pose,channel,lamps,other,1,.53f,.76f,.60f,far);
                }
            }
        } finally {pose.popPose();}
    }

    private static void display(PoseStack pose,MultiBufferSource channel,int lamps,
                                CabinetView model,float x,float y,float w,float h,boolean far) {
        if(model==null)return;
        pose.pushPose();
        try {
            // 模型深度位于 [6.4,13.12]/16；灯条与柜架的实体面均在该盒之外。
            pose.translate(x,y,-.11);
            CabinetSample.of(model).draw(pose,channel,lamps,w,h,.42f,0,0,far);
        } finally {pose.popPose();}
    }
}
