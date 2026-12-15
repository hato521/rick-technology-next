package cn.zzydd.mcmod.rick_technology.client.render;

import net.minecraft.world.phys.Vec3;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * Trim just the visible skull silhouette out of the observation membrane. Intersections sit
 * on the original rendered triangles and inherit their UVs. Moving their corners along view
 * rays instead creates folded, nearly coplanar polygons and visible stripes at grazing angles.
 */
final class PortalHeadCutout {
    record Vertex(float x,float y,float z,float u,float v) {
        Vertex towards(Vertex b,double t) {
            return new Vertex((float)(x+(b.x-x)*t),(float)(y+(b.y-y)*t),(float)(z+(b.z-z)*t),
                    (float)(u+(b.u-u)*t),(float)(v+(b.v-v)*t));
        }
    }
    private record Point(double x,double y) {}
    private record Plane(double x,double y,double z,double offset) {
        double distance(Vertex p) { return x*p.x+y*p.y+z*p.z+offset; }
        boolean inside(float[] quad,int i) {
            return x*quad[i]+y*quad[i+1]+z*quad[i+2]+offset >= 0;
        }
    }
    private record Cone(Plane[] edges) {
        // 1 is entirely covered, -1 entirely outside, and 0 straddles a silhouette edge.
        int classify(float[] quad) {
            boolean covered=true;
            for(Plane edge:edges) {
                int count=(edge.inside(quad,0)?1:0)+(edge.inside(quad,5)?1:0)
                        +(edge.inside(quad,10)?1:0)+(edge.inside(quad,15)?1:0);
                if(count==0)return -1;
                if(count<4)covered=false;
            }
            return covered?1:0;
        }

        int classify(List<Vertex> polygon) {
            boolean covered=true;
            for(Plane edge:edges) {
                boolean inside=false,outside=false;
                for(int i=0;i<polygon.size();i++) {
                    if(edge.distance(polygon.get(i))>=0)inside=true; else outside=true;
                }
                if(!inside)return -1;
                if(outside)covered=false;
            }
            return covered?1:0;
        }

        void subtract(List<Vertex> polygon,List<List<Vertex>> result) {
            int relation=classify(polygon);
            if(relation<0)result.add(polygon);
            if(relation!=0)return;
            for(Plane edge:edges) {
                // Most edges of a partial mask leave the current polygon intact. Preserve
                // its winding directly instead of copying every vertex into a new list.
                int negative=0;
                for(int i=0;i<polygon.size();i++)if(edge.distance(polygon.get(i))<0)negative++;
                if(negative==0)continue;
                if(negative==polygon.size()) { result.add(polygon);return; }
                var inside=new ArrayList<Vertex>(polygon.size()+1);
                var outside=new ArrayList<Vertex>(polygon.size()+1);
                Vertex a=polygon.get(polygon.size()-1);
                double da=edge.distance(a);
                for(int i=0;i<polygon.size();i++) {
                    Vertex b=polygon.get(i);
                    double db=edge.distance(b);
                    if((da<0)!=(db<0)) {
                        Vertex hit=a.towards(b,da/(da-db));
                        inside.add(hit); outside.add(hit);
                    }
                    (db<0?outside:inside).add(b);
                    a=b;da=db;
                }
                if(outside.size()>=3)result.add(outside);
                if(inside.size()<3)return;
                polygon=inside;
            }
        }
    }

    private final Vec3 centre;
    private final List<Cone> cones;

    private PortalHeadCutout(Vec3 centre,List<Cone> cones) { this.centre=centre;this.cones=cones; }

    static PortalHeadCutout of(Vec3 eye,Vec3 centre,Vec3 u,Vec3 v,Vec3 n,PeekHeadLayers.Layer[] layers) {
        Vec3 forward=centre.subtract(eye).normalize();
        Vec3 right=forward.cross(Math.abs(forward.y)>.95 ? new Vec3(1,0,0) : new Vec3(0,1,0)).normalize();
        Vec3 up=right.cross(forward);
        List<Cone> cones=new ArrayList<>();
        int first=0;
        for(int i=1;i<layers.length;i++)if(layers[i].solidCube())first=i;
        for(int i=first;i<layers.length;i++)for(Vec3[] patch:layers[i].patches()) {
            List<Point> projected=new ArrayList<>(patch.length);
            for(Vec3 local:patch) {
                Vec3 pos=centre.add(local.dot(u),local.dot(v),local.dot(n)).subtract(eye);
                double distance=pos.dot(forward);
                projected.add(new Point(pos.dot(right)/distance,pos.dot(up)/distance));
            }
            List<Point> hull=hull(projected);
            if(hull.size()<3)continue;
            // All half-spaces pass through the eye. Classification and edge interpolation stay
            // in 3-D; perspective-correct texturing works on both Forge and shader-pack materials.
            var planes=new Plane[hull.size()];
            Point a=hull.get(hull.size()-1);
            for(int j=0;j<hull.size();j++) {
                Point b=hull.get(j);
                double dx=b.x-a.x, dy=b.y-a.y;
                Vec3 normal=up.scale(dx).subtract(right.scale(dy)).add(forward.scale(dy*a.x-dx*a.y));
                planes[j]=new Plane(normal.x,normal.y,normal.z,-normal.dot(eye));
                a=b;
            }
            cones.add(new Cone(planes));
        }
        return new PortalHeadCutout(centre,cones);
    }

    private static List<Point> hull(List<Point> pts) {
        pts.sort(Comparator.comparingDouble(Point::x).thenComparingDouble(Point::y));
        Point[] ring=new Point[2*pts.size()];
        int size=0;
        for(Point p:pts) {
            while(size>=2 && turn(ring[size-2],ring[size-1],p)<=1e-12)size--;
            ring[size++]=p;
        }
        int lower=size+1;
        for(int i=pts.size()-2;i>=0;i--) {
            Point p=pts.get(i);
            while(size>=lower && turn(ring[size-2],ring[size-1],p)<=1e-12)size--;
            ring[size++]=p;
        }
        return Arrays.asList(ring).subList(0,size-1);
    }
    private static double turn(Point a,Point b,Point c) {
        return (b.x-a.x)*(c.y-a.y)-(b.y-a.y)*(c.x-a.x);
    }

    @FunctionalInterface interface Output {
        void add(float x,float y,float z,float u,float v);
        default void add(Vertex p) { add(p.x,p.y,p.z,p.u,p.v); }
    }

    /** Minecraft batches quads. A cut quad is split on its native diagonal and any resulting
     * triangle is submitted with a repeated last vertex; this introduces no new area or depth. */
    static final class Mesh implements Output {
        private final List<PortalHeadCutout> masks;
        // Draw-local scratch. Keep XYZ and UV in the exact incoming order and only materialize
        // clipping vertices when an edge actually crosses this quad.
        private final float[] quad=new float[4*5];
        private final List<Cone> borders=new ArrayList<>();
        private List<List<Vertex>> remaining=new ArrayList<>(), next=new ArrayList<>();
        private int size;
        private final Output output;

        Mesh(List<PortalHeadCutout> masks,Output output) { this.masks=masks;this.output=output; }
        @Override public void add(float x,float y,float z,float u,float v) {
            quad[size++]=x;quad[size++]=y;quad[size++]=z;quad[size++]=u;quad[size++]=v;
            if(size<quad.length)return;
            size=0;
            borders.clear();
            for(int m=0;m<masks.size();m++) {
                var mask=masks.get(m);
                boolean near=false;
                for(int i=0;i<quad.length;i+=5)
                    if(Math.abs(quad[i]-mask.centre.x)<1.1 && Math.abs(quad[i+1]-mask.centre.y)<1.1) { near=true;break; }
                if(!near)continue;
                for(int c=0;c<mask.cones.size();c++) {
                    Cone cone=mask.cones.get(c);
                    int relation=cone.classify(quad);
                    if(relation>0)return;
                    if(relation==0)borders.add(cone);
                }
            }
            if(borders.isEmpty()) {
                for(int i=0;i<quad.length;i+=5)output.add(quad[i],quad[i+1],quad[i+2],quad[i+3],quad[i+4]);
                return;
            }
            Vertex a=corner(0), c=corner(10);
            triangle(a,corner(5),c);
            triangle(a,c,corner(15));
        }
        private Vertex corner(int i) {
            return new Vertex(quad[i],quad[i+1],quad[i+2],quad[i+3],quad[i+4]);
        }
        private void triangle(Vertex a,Vertex b,Vertex c) {
            remaining.clear();
            remaining.add(List.of(a,b,c));
            for(Cone border:borders) {
                next.clear();
                for(List<Vertex> poly:remaining)border.subtract(poly,next);
                if(next.isEmpty())return;
                var swap=remaining;
                remaining=next;
                next=swap;
            }
            for(List<Vertex> poly:remaining)for(int i=2;i<poly.size();i++) {
                output.add(poly.get(0));output.add(poly.get(i-1));output.add(poly.get(i));output.add(poly.get(i));
            }
        }
    }
}
