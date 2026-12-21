package cn.zzydd.mcmod.rick_technology.client.gun;

import cn.zzydd.mcmod.rick_technology.api.GunMounts;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;

/** 只用于目录小图和远景的静态标准核心。完整展品、手持和检视仍走 GunItemRenderer。 */
final class CabinetCoreIcon {
    private static final int AROUND=8, ROWS=4;
    // 与 ShaderPackCore 的柜内玻璃共用透明度纹理，避免光影把顶点 alpha 当作遮蔽度。
    private static final RenderType MATERIAL=RenderType.entityTranslucentCull(
            new ResourceLocation("rick_technology","textures/item/portal_gun/display_glass.png"));
    private record Vertex(float x,float y,float z,float nx,float ny,float nz,float u) {}
    private static final Vertex[] VERTICES=bake();

    private static Vertex[] bake() {
        var mesh=new Vertex[2*AROUND*ROWS*4];
        int n=0;
        for(int layer=0;layer<2;layer++) {
            float r=layer==0?.35f:.68f,h=layer==0?.35f:1.03f,u=(layer==0?255.5f:33.5f)/256;
            for(int i=0;i<AROUND;i++)for(int j=0;j<ROWS;j++)for(int k=0;k<4;k++) {
                double a=(i+(k>=2?1:0))*2*Math.PI/AROUND;
                double lat=(j+(k==1||k==2?1:0))*Math.PI/ROWS-Math.PI/2;
                float x=(float)(Math.cos(lat)*Math.cos(a));
                float y=(float)Math.sin(lat);
                float z=(float)(Math.cos(lat)*Math.sin(a));
                mesh[n++]=new Vertex(x*r,.93f+y*h,z*r,x,y,z,u);
            }
        }
        return mesh;
    }

    static void draw(PoseStack pose,MultiBufferSource buffers,GunMounts mount,boolean yellow,float strength) {
        pose.pushPose();
        try {
            pose.translate(mount.core().x(),mount.core().y(),mount.core().z());
            pose.mulPose(Axis.ZP.rotationDegrees(mount.coreTilt()));
            pose.scale(mount.coreScale(),mount.coreScale(),mount.coreScale());
            var transform=pose.last();
            var out=buffers.getBuffer(MATERIAL);
            int r=(int)((yellow?255:125)*strength),g=(int)((yellow?212:255)*strength),b=(int)((yellow?52:79)*strength);
            for(var v:VERTICES)out.vertex(transform.pose(),v.x,v.y,v.z).color(r,g,b,255)
                    .uv(v.u,.5f).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(LightTexture.FULL_BRIGHT)
                    .normal(transform.normal(),v.nx,v.ny,v.nz).endVertex();
        } finally {pose.popPose();}
    }

    private CabinetCoreIcon() {}
}
