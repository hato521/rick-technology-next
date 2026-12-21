package cn.zzydd.mcmod.rick_technology.client.gun;

import cn.zzydd.mcmod.rick_technology.api.GunMounts;
import cn.zzydd.mcmod.rick_technology.client.api.GunModelDefinition.Core;
import com.mojang.blaze3d.vertex.*;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;

/** Vanilla translucent material if a resource pack makes the custom shader unavailable. */
final class GunCoreFallback {
    private static final ResourceLocation WHITE=new ResourceLocation("rick_technology","textures/item/portal_gun/white.png");
    static void draw(PoseStack pose,MultiBufferSource buffers,GunMounts m,boolean yellow,float strength,Core core) {
        pose.pushPose();
        try{
            pose.translate(m.core().x(),m.core().y(),m.core().z());pose.mulPose(Axis.ZP.rotationDegrees(m.coreTilt()));
            pose.scale(m.coreScale(),m.coreScale(),m.coreScale());
            var v=buffers.getBuffer(RenderType.entityTranslucent(WHITE));
            for(int i=0;i<16;i++)for(int j=0;j<8;j++){
                quad(pose,v,i,j,yellow,strength,false);
                if(core==Core.STANDARD)quad(pose,v,i,j,yellow,strength,true);
            }
            if(core==Core.CYLINDER)CoreGeometry.cylinder((x,y,z,color,nx,ny,nz)->
                    v.vertex(pose.last().pose(),(float)x,(float)y,(float)z)
                     .color(.38f,.96f,.36f,.23f).uv(0,0).overlayCoords(OverlayTexture.NO_OVERLAY)
                     .uv2(LightTexture.FULL_BRIGHT).normal(pose.last().normal(),(float)nx,(float)ny,(float)nz).endVertex(),true,1);
        }finally{pose.popPose();}
    }
    private static void quad(PoseStack pose,VertexConsumer v,int i,int j,boolean yellow,float strength,boolean glass) {
        for(int k=0;k<4;k++){
            double a=(i+(k>=2?1:0))*Math.PI/8, lat=(j+(k==1||k==2?1:0))*Math.PI/8-Math.PI/2;
            float r=(float)Math.cos(lat),y=(float)Math.sin(lat),x=r*(float)Math.cos(a),z=r*(float)Math.sin(a);
            float radius=glass?.68f:.35f;
            float l=(float)Math.sqrt(strength);
            v.vertex(pose.last().pose(),x*radius,.93f+y*(glass?1.03f:.35f),z*radius)
                    .color(yellow?l:.49f*l,yellow?.82f*l:l,.31f*l,glass?.13f:1f).uv(0,0)
                    .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(LightTexture.FULL_BRIGHT).normal(pose.last().normal(),x,y,z).endVertex();
        }
    }
}
