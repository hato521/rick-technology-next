package cn.zzydd.mcmod.rick_technology.client.render;

import cn.zzydd.mcmod.rick_technology.entity.PortalPeekHead;
import com.mojang.blaze3d.platform.NativeImage;
import cn.zzydd.mcmod.rick_technology.client.peek.PortalPeekClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.HttpTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.phys.Vec3;

/** World-space shape of the liquid against a rotated skull. The furthest rear texels choose
 * the point of attachment and the projected back faces provide the contact area's shape. */
public final class PortalHeadContact {
    public static final double MAX_REACH = .82;
    private static final double CONTACT_BAND = 1.0 / 64;
    private static final double BACK_PATCH = .90;
    private final double x,y,width,height,centreDepth,half;
    private final Vec3 across,vertical,normal;
    private final Vec3[] outline = new Vec3[3];
    private final float supportDepth;
    private final PeekHeadLayers.Layer[] layers;
    private final boolean drawsHead;

    private PortalHeadContact(double x,double y,double width,double height,double depth,double centreDepth,
                              double half,Vec3 across,Vec3 vertical,Vec3 normal,PeekHeadLayers.Layer[] layers,boolean drawsHead) {
        this.x=x;this.y=y;this.width=width;this.height=height;this.supportDepth=(float)depth;
        this.centreDepth=centreDepth;this.half=half;this.across=across;this.vertical=vertical;this.normal=normal;
        this.layers=layers;this.drawsHead=drawsHead;
        for(int i=0;i<3;i++){
            // Normals of the projected box edges form the six supporting lines of its silhouette.
            double a=-component(vertical,i), b=component(across,i);
            Vec3 axis=across.scale(a).add(vertical.scale(b));
            double extent=half*(Math.abs(axis.x)+Math.abs(axis.y)+Math.abs(axis.z));
            outline[i]=extent<1e-8?Vec3.ZERO:new Vec3(a/extent,b/extent,0);
        }
    }

    public static void skinUploaded(HttpTexture texture,NativeImage pixels) { PeekHeadLayers.uploaded(texture,pixels); }

    public static void reloadMaterials() { PeekHeadLayers.reload(); }

    public static PortalHeadContact at(PortalPeekHead head, Vec3 faceCentre, Vec3 u, Vec3 v, Vec3 outward,float partial) {
        float yaw = Mth.rotLerp(partial,head.yHeadRotO,head.yHeadRot);
        float pitch = Mth.lerp(partial,head.xRotO,head.getXRot());
        Vec3 forward = Vec3.directionFromRotation(pitch,yaw);
        Vec3 right = Vec3.directionFromRotation(0,yaw - 90);
        Vec3 up = forward.cross(right);
        Vec3 centre = head.getPosition(partial).add(0,head.getBbHeight() * .5,0).add(head.interpolatedHullCorrection(partial));
        Vec3 localNormal=new Vec3(outward.dot(right),outward.dot(up),outward.dot(forward));
        PeekHeadLayers.Layer[] layers={PeekHeadLayers.BASE,PeekHeadLayers.hat(head),PeekHeadLayers.helmet(head)};
        double nearest=Double.POSITIVE_INFINITY;
        for(var layer:layers) for(Vec3 p:layer.points()) nearest=Math.min(nearest,p.dot(localNormal));
        // Near a face-on view its four corners are equally close. Near a grazing view the same
        // continuous selection reduces to an edge or a single corner instead of jumping across the face.
        double sum=0,sumX=0,sumY=0,sumXX=0,sumYY=0;
        Vec3 localU=new Vec3(u.dot(right),u.dot(up),u.dot(forward)),localV=new Vec3(v.dot(right),v.dot(up),v.dot(forward));
        for(var layer:layers) for(Vec3 p:layer.points()) {
            double t=1-(p.dot(localNormal)-nearest)/CONTACT_BAND;
            if(t<=0)continue;
            double w=t*t*(3-2*t),px=p.dot(localU),py=p.dot(localV);
            sum+=w;sumX+=px*w;sumY+=py*w;sumXX+=px*px*w;sumYY+=py*py*w;
        }
        double x=sumX/sum,y=sumY/sum;
        double wx=Math.sqrt(Math.max(0,sumXX/sum-x*x)),wy=Math.sqrt(Math.max(0,sumYY/sum-y*y));
        double centreDepth=centre.subtract(faceCentre).dot(outward);
        double half=cn.zzydd.mcmod.rick_technology.portal.PortalPeekSurface.headHalfWidth(
                head.getItemBySlot(EquipmentSlot.HEAD),head.showsHat());
        var player=Minecraft.getInstance().player;
        boolean drawsHead=player!=null && !PortalPeekClient.hideLocalHead(head.getOwnerId()) && !head.isInvisibleTo(player);
        return new PortalHeadContact(x,y,.050+.40*wx,.050+.40*wy,Math.max(0,centreDepth+nearest),
                centreDepth,half,localU,localV,localNormal,layers,drawsHead);
    }

    private static double component(Vec3 value,int index) {
        return index==0?value.x:index==1?value.y:value.z;
    }

    float silhouette(double u,double v) {
        double size=0;
        for(Vec3 edge:outline)size=Math.max(size,Math.abs(edge.x*u+edge.y*v));
        return (float)size;
    }

    private static float shoulder(double d) {
        float t=Mth.clamp((float)d,0,1);
        return 1-t*t*(3-2*t);
    }

    private float nearSupport(double u,double v) {
        double dx=u-x,dy=v-y;
        double dist=Math.sqrt(dx*dx/(width*width)+dy*dy/(height*height));
        if(dist<=1)return 1;
        return shoulder(Math.sqrt(dx*dx+dy*dy)*(1-1/dist)/.19);
    }

    float weight(double u,double v,float silhouette) {
        float back=silhouette<=BACK_PATCH?1:shoulder(Math.sqrt(u*u+v*v)*(1-BACK_PATCH/silhouette)/.30);
        return Math.max(back,nearSupport(u,v));
    }

    float height(double u,double v,float silhouette) {
        // The base skull is opaque even where the player's optional hat is transparent.
        // Follow that back surface across the patch. Opaque hats/helmets take precedence in depth.
        double baseSilhouette=silhouette*half/.25;
        double inset=baseSilhouette>BACK_PATCH?BACK_PATCH/baseSilhouette:1;
        double rear=Double.NEGATIVE_INFINITY;
        for(int i=0;i<3;i++){
            double n=component(normal,i);
            if(Math.abs(n)<1e-7)continue;
            double p=(component(across,i)*u+component(vertical,i)*v)*inset;
            rear=Math.max(rear,(-Math.copySign(.25,n)-p)/n);
        }
        // At the back face, a tiny seam bridges depth quantization and the transparent space
        // between the base and its outer layer. Taper back to the observed support outside it.
        double cap=Math.max(supportDepth,Math.min(centreDepth,centreDepth+rear+1.0/96));
        return (float)Mth.lerp(shoulder((silhouette-BACK_PATCH)/.18),supportDepth,cap);
    }

    PortalHeadCutout cutout(Vec3 eye,double contactX,double contactY,int sign) {
        Vec3 centre=new Vec3(contactX,contactY,centreDepth*sign);
        if (!drawsHead || eye.z*sign < -.025 || eye.distanceTo(centre)<half*1.75+.10) return null;
        return PortalHeadCutout.of(eye,centre,across,vertical,normal.scale(sign),layers);
    }
}
