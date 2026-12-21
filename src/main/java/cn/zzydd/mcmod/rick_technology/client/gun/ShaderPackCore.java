package cn.zzydd.mcmod.rick_technology.client.gun;

import cn.zzydd.mcmod.rick_technology.client.api.GunModelDefinition.Core;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import java.util.ArrayList;
import java.util.function.Consumer;
import static java.lang.Math.*;

/** Shader packs own the hand/entity framebuffer, program and flush. Submit real positions, normals,
 * ordinary albedo and lightmap coordinates to their supplied buffer. The normal path's private VBO
 * contains curve parameters and its single-colour shader cannot fill a pack's G-buffer attachments. */
final class ShaderPackCore {
    private static final float TAU=(float)(2*PI);
    private static final ResourceLocation WHITE=texture("white"),GREEN=texture("folds_green"),GOLD=texture("folds_yellow");
    private static final float[] HEIGHT={1.97f,.155f,1.34f,.23f,1.88f,.32f,1.74f,.165f,1.15f};
    private static final RenderType METAL=RenderType.entityCutoutNoCull(WHITE);
    private static final RenderType SHELL=RenderType.entityTranslucentCull(WHITE);
    private static final RenderType DISPLAY_GLASS=RenderType.entityTranslucentCull(texture("display_glass"));
    private static final RenderType TANK_WALL=RenderType.entityTranslucentCull(texture("garage/fluid"));
    private static final RenderType[] FOLDS={RenderType.entityCutoutNoCull(GREEN),RenderType.entityCutoutNoCull(GOLD)};
    private static ResourceLocation texture(String name){return new ResourceLocation("rick_technology","textures/item/portal_gun/"+name+".png");}

    private record Surface(float x,float y,float z,int color,float nx,float ny,float nz){}
    private static Surface[] surface(Consumer<CoreGeometry.SurfaceVertex> generate){
        var out=new ArrayList<Surface>();
        generate.accept((x,y,z,color,nx,ny,nz)->out.add(new Surface((float)x,(float)y,(float)z,color,(float)nx,(float)ny,(float)nz)));
        return out.toArray(Surface[]::new);
    }
    private final Surface[] socket,glass,tank;
    private boolean cylinder;
    private final Vector3f[] sphere,deformed,points,rays,normals;
    private final int around,rows,steps,sides;
    private final int[] quads;
    private final float[] circleX,circleY;
    private final Vector3f center=new Vector3f(),end=new Vector3f(),axis=new Vector3f(),side=new Vector3f(),cross=new Vector3f();
    private final Vector3f eye=new Vector3f(),direction=new Vector3f();
    private final Matrix4f inverse=new Matrix4f();
    private float time,wave;

    ShaderPackCore(boolean compact){
        socket=surface(s->CoreGeometry.socket(s,compact));
        glass=surface(s->CoreGeometry.glass(s,compact));
        tank=surface(s->CoreGeometry.cylinder(s,compact,compact?2:5));
        around=compact?12:24;rows=compact?8:14;steps=compact?9:20;sides=compact?4:6;
        sphere=vectors((around+1)*(rows+1));deformed=vectors(sphere.length);
        quads=new int[around*rows*4];int out=0;
        for(int j=0;j<=rows;j++)for(int i=0;i<=around;i++){
            int k=j*(around+1)+i;double lat=(.5-(double)j/rows)*PI,lon=((double)i/around-.5)*TAU;
            sphere[k].set((float)(sin(lon)*cos(lat)),(float)sin(lat),(float)(cos(lon)*cos(lat)));
            if(i<around&&j<rows){quads[out++]=k;quads[out++]=k+around+1;quads[out++]=k+around+2;quads[out++]=k+1;}
        }
        points=vectors(steps+1);rays=vectors((steps+1)*sides);normals=vectors(rays.length);
        circleX=new float[sides];circleY=new float[sides];
        for(int i=0;i<sides;i++){circleX[i]=(float)cos(TAU*i/sides);circleY[i]=(float)sin(TAU*i/sides);}
    }
    private static Vector3f[] vectors(int count){
        var values=new Vector3f[count];for(int i=0;i<count;i++)values[i]=new Vector3f();return values;
    }
    void draw(PoseStack poses,MultiBufferSource buffers,CoreMotion motion,boolean gold,int light,int overlay,Core core){
        cylinder=core==Core.CYLINDER;
        var pose=poses.last();
        time=motion.waveTime();wave=TAU*motion.foldCycle();
        center.set(.008f*sine(37*time)+.005f*sine(31*time+1.1f),.89f+.010f*sine(35*time+1.4f),.010f*sine(43*time+.8f));
        inverse.set(RenderSystem.getModelViewMatrix()).mul(pose.pose()).invert().transformPosition(eye.zero());
        if(core==Core.STANDARD){
            var metal=buffers.getBuffer(METAL);
            for(var v:socket){
                int r=v.color>>16&255,g=v.color>>8&255,b=v.color&255;
                vertex(metal,pose,v.x,v.y,v.z,gold?min(255,(int)(r*1.28)):r,g,gold?(int)(b*.68):b,255,.5f,.5f,light,overlay,v.nx,v.ny,v.nz);
            }
        }
        int brightness=(int)round(255*sqrt(motion.intensity()));
        nucleus(buffers.getBuffer(FOLDS[gold?1:0]),pose,brightness,motion.foldCycle(),overlay);
        // Each strand uses the same independent seed, smooth age envelope and wall clearance as gun_core.vsh.
        var wire=buffers.getBuffer(METAL);
        for(int lane=0;lane<HEIGHT.length;lane++){
            strand(wire,pose,motion,lane,false,brightness,gold,overlay);
            if(lane==0||lane==4||lane==7)strand(wire,pose,motion,lane,true,brightness,gold,overlay);
        }
        if(core==Core.ENERGY_ONLY)return;
        if(cylinder){
            tankWall(buffers.getBuffer(TANK_WALL),pose,brightness,gold,overlay);
            return;
        }
        boolean inBlock=buffers instanceof GunItemRenderer.BlockDisplay;
        var outer=buffers.getBuffer(inBlock?DISPLAY_GLASS:SHELL);
        for(var v:glass){
            direction.set(eye).sub(v.x,v.y,v.z).normalize();
            float face=abs(direction.dot(v.nx,v.ny,v.nz));
            float edge=1-min(1,face);edge*=edge;
            float glint=smooth(.89f,.995f,-.61f*v.nx+.24f*v.ny+.75f*v.nz);
            int alpha=round(21+93*edge+40*glint);
            // Mellow 的方块实体通道把顶点 alpha 乘入颜色。只对柜内陈列把透明度移到纹理的横坐标。
            vertex(outer,pose,v.x,v.y,v.z,gold?206:130,gold?180:209,gold?94:160,
                    inBlock?255:alpha,inBlock?(alpha+.5f)/256f:.5f,.5f,light,overlay,v.nx,v.ny,v.nz);
        }
    }
    // Mellow 的 entity 通道会把逐顶点透明度显示成三角斑。流纹、透明度用周期纹理插值，
    // 接缝两端差一个完整周期，不沿着反方向跨过整张贴图。相位仍取这把枪的普通液时钟。
    private void tankWall(VertexConsumer out,PoseStack.Pose pose,int brightness,boolean gold,int overlay){
        int columns=around==12?16:48;
        for(int i=0;i<tank.length;i++){
            var v=tank[i];
            float u=((i/4)%columns+(i%4>=2?1:0))/(float)columns;
            float t=v.y/1.9f;
            float x=u+time/(4*TAU)+.045f*sine(5*t+time*2);
            float y=t+.075f*sine(u*TAU*2-time*2)+.045f*sine(time);
            vertex(out,pose,v.x,v.y,v.z,brightness,gold?round(.76f*brightness):brightness,
                    gold?round(.45f*brightness):brightness,255,x,y,LightTexture.FULL_BRIGHT,overlay,v.nx,v.ny,v.nz);
        }
    }
    private void nucleus(VertexConsumer v,PoseStack.Pose pose,int brightness,float cycle,int overlay){
        int frame=min(47,(int)(cycle*48));float tx=frame%8,ty=frame/8;
        for(int i=0;i<sphere.length;i++){
            var q=sphere[i];
            float skin=1+.067f*sine(4.5f*q.x+2*q.y+1.4f*sine(2*time))*sine(4*q.y-1.6f*q.z+.6f*sine(5*time))
                +.022f*sine(4*q.x+6*q.y+3*q.z+36*time)+.016f*sine(-7*q.x+2*q.y+5*q.z-43*time)
                +.053f*sine(4*q.z+2*q.y+1.4f)*(float)cos(3*q.x-1.5f*q.y);
            deformed[i].set(q).mul(.375f*skin,.35f*skin,.337f*skin).add(center);
        }
        for(int i:quads){
            var p=deformed[i];var n=sphere[i];
            float u=((i%(around+1))/(float)around*95+.5f)/96, h=((i/(around+1))/(float)rows*47+.5f)/48;
            vertex(v,pose,p.x,p.y,p.z,brightness,brightness,brightness,255,(tx+u)/8,(ty+h)/6,LightTexture.FULL_BRIGHT,overlay,n.x,n.y,n.z);
        }
    }
    private static float sine(float x){return (float)sin(x);}
    private static float pick(float seed){double x=sin((float)(seed*1.7219f))*15117.371;return (float)(x-floor(x));}
    private static float mix(float a,float b,float f){return a+(b-a)*f;}
    private static float smooth(float lo,float hi,float x){float f=max(0,min(1,(x-lo)/(hi-lo)));return f*f*(3-2*f);}
    private float wall(float y){if(cylinder)return .68f;float h=max(0,y-1.38f);return (float)sqrt(max(.014f,.68f*.68f-h*h));}
    private void parent(Vector3f out,float s,int lane,float seed){
        float envelope=sine((float)PI*s), hand=(lane&1)==0?-1:1;
        float bend=mix(.17f,.37f,pick(seed+18));
        float phi=lane*2.4f+.45f+(pick(seed)-.5f)*1.18f+hand*(.26f*s+.48f*smooth(.55f,1,s))
            +envelope*(bend*sine(mix(7,12,pick(seed+8))*s+wave+.25f*seed)+.12f*sine(16*s-3.5f*time+.7f*seed))+.10f*sine(2*time+seed)*s;
        float y=mix(center.y,HEIGHT[lane]+.11f*(pick(seed+11)-.5f),s)+envelope*(.084f*sine(8*s+2.5f*time+seed)+.034f*sine(18*s-3*time+seed));
        y=max(.117f,min(cylinder?1.84f:1.999f,y));float limit=wall(y)-.03f;
        float r=min(limit,mix(.13f,limit,smooth(0,.72f,s))+envelope*(.05f*sine(8*s-3.5f*time+seed)-.023f*sine(16*s+2*time+seed)));
        out.set(r*(float)cos(phi),y,r*sine(phi));
    }
    private void strand(VertexConsumer v,PoseStack.Pose pose,CoreMotion clock,int lane,boolean fork,int brightness,boolean gold,int overlay){
        float seed=clock.seeds[lane],age=clock.ages[lane];
        if(fork)age=max(0,min(1,(age-.14f)/.83f));
        float life=smooth(0,mix(.10f,.22f,pick(seed+7)),age)*(1-smooth(mix(.65f,.82f,pick(seed+19)),1,age));
        if(fork)life*=smooth(.08f,.42f,pick(seed+24));
        if(life<.015f)return;
        int segments=fork?max(5,steps*2/3):steps;
        float forkStart=.32f+.34f*pick(seed+3), growth=mix(.4f,1,smooth(0,.25f,age));
        if(fork){int other=lane==0?6:lane==4?2:3;parent(end,.82f,other,clock.seeds[other]);}
        for(int i=0;i<=segments;i++){
            float s=i*growth/segments;var p=points[i];
            parent(p,fork?mix(forkStart,.96f,s):s,lane,seed);
            if(fork){
                float f=smooth(.05f,1,s),first=(float)atan2(p.z,p.x),angle=(float)atan2(end.z,end.x)-first;
                p.y=max(.117f,min(cylinder?1.84f:1.999f,mix(p.y,end.y,f)+.065f*sine((float)PI*s)*sine(8*s+2*time+seed)));
                float r=min(wall(p.y)-.027f,mix((float)hypot(p.x,p.z),(float)hypot(end.x,end.z),f));
                float phi=first+f*(float)atan2(sin(angle),cos(angle));p.x=r*(float)cos(phi);p.z=r*sine(phi);
            }
        }
        for(int i=0;i<=segments;i++){
            var p=points[i];float s=i*growth/segments;
            axis.set(points[min(segments,i+1)]).sub(points[max(0,i-1)]).add(0,.00001f,0).normalize();
            side.set(p.x,.19f,p.z).cross(axis).add(.00002f,0,0).normalize();axis.cross(side,cross);
            float width=mix(.0060f,.0101f,pick(seed+5))*mix(1,.75f,s)*(1+.16f*sine(9*s-5.5f*time+seed))*life*(fork?.55f:1);
            for(int j=0;j<sides;j++){
                int k=i*sides+j;
                normals[k].set(side).mul(circleX[j]).fma(circleY[j],cross);
                rays[k].set(p).fma(width*(i==segments?.35f:1f),normals[k]);
            }
        }
        for(int i=0;i<segments;i++)for(int j=0;j<sides;j++){
            int a=i*sides+j,b=i*sides+(j+1)%sides;
            rayVertex(v,pose,a,brightness,gold,overlay);rayVertex(v,pose,b,brightness,gold,overlay);
            rayVertex(v,pose,b+sides,brightness,gold,overlay);rayVertex(v,pose,a+sides,brightness,gold,overlay);
        }
    }
    private void rayVertex(VertexConsumer v,PoseStack.Pose pose,int i,int light,boolean gold,int overlay){
        var p=rays[i];var n=normals[i];
        vertex(v,pose,p.x,p.y,p.z,gold?light:round(light*.61f),gold?round(light*.84f):light,
                round(light*(gold?.22f:.32f)),255,.5f,.5f,LightTexture.FULL_BRIGHT,overlay,n.x,n.y,n.z);
    }
    private static void vertex(VertexConsumer v,PoseStack.Pose pose,float x,float y,float z,int r,int g,int b,int a,float u,float t,int light,int overlay,float nx,float ny,float nz){
        v.vertex(pose.pose(),x,y,z).color(r,g,b,a).uv(u,t).overlayCoords(overlay).uv2(light).normal(pose.normal(),nx,ny,nz).endVertex();
    }
}
