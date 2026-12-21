package cn.zzydd.mcmod.rick_technology.client.gun;

import com.mojang.blaze3d.vertex.*;
import java.util.function.Consumer;

/** Static, local-space surfaces. Both colours and every liquid tier use the very same buffers. */
final class CoreGeometry implements AutoCloseable {
    static final VertexFormat FORMAT = DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL;
    static final int LANES = 9;
    private static final int WHITE = 0xffffff;
    final VertexBuffer socket, nucleus, strands, glass, cylinder;
    private final BufferBuilder builder = new BufferBuilder(180_000);

    private final boolean compact;
    @FunctionalInterface interface SurfaceVertex {
        void put(double x,double y,double z,int color,double nx,double ny,double nz);
    }
    private static SurfaceVertex surface(BufferBuilder b){
        return (x,y,z,rgb,nx,ny,nz)->vertex(b,x,y,z,0,0,rgb,nx,ny,nz);
    }
    CoreGeometry(boolean compact) {
        this.compact=compact;
        socket = upload(b->socket(surface(b),compact));
        nucleus = upload(b -> grid(compact?12:32, compact?8:20, (u,v) -> {
            double angle = 2*Math.PI*u, lat = (v-.5)*Math.PI;
            double x = Math.cos(lat)*Math.cos(angle), y = Math.sin(lat), z = Math.cos(lat)*Math.sin(angle);
            vertex(b,x,y,z,u,v,WHITE,x,y,z);
        }));
        glass = upload(b -> glass(surface(b),compact));
        cylinder = upload(b -> cylinder(surface(b),compact,1));
        strands = upload(b -> {
            for (int i=0; i<LANES; i++) {
                tube(b,i,false);
                if (i==0 || i==4 || i==7) tube(b,i,true);
            }
        });
    }

    private VertexBuffer upload(Consumer<BufferBuilder> write) {
        builder.begin(VertexFormat.Mode.QUADS, FORMAT);
        write.accept(builder);
        VertexBuffer buffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
        buffer.bind();
        buffer.upload(builder.end());
        VertexBuffer.unbind();
        return buffer;
    }

    private interface Surface { void point(double u,double v); }

    private static void grid(int columns,int rows,Surface surface) {
        for (int j=0;j<rows;j++) for (int i=0;i<columns;i++) {
            double u=(double)i/columns, u1=(double)(i+1)/columns;
            double v=(double)j/rows, v1=(double)(j+1)/rows;
            surface.point(u,v); surface.point(u,v1); surface.point(u1,v1); surface.point(u1,v);
        }
    }

    private static void vertex(BufferBuilder b,double x,double y,double z,double u,double v,
                               int rgb,double nx,double ny,double nz) {
        b.vertex(x,y,z).uv((float)u,(float)v).color(rgb>>16&255,rgb>>8&255,rgb&255,255)
                .normal((float)nx,(float)ny,(float)nz).endVertex();
    }

    // 罐的金属上下盖由型号外壳提供。光影材质与原生 VBO 共用同一壁面。
    static void cylinder(SurfaceVertex out,boolean compact,int rows){
        grid(compact?16:48,rows,(u,v)->glassVertex(out,u,1.90*v,.68,0));
    }
    static void glass(SurfaceVertex out,boolean compact){
        grid(compact?16:48,1,(u,v)->glassVertex(out,u,.065+1.315*v,.68,0));
        grid(compact?16:48,compact?5:14,(u,v)->{
            double lat=v*Math.PI/2;
            glassVertex(out,u,1.38+.68*Math.sin(lat),.68*Math.cos(lat),lat);
        });
    }
    private static void glassVertex(SurfaceVertex b,double u,double y,double r,double lat) {
        double a=u*2*Math.PI, x=Math.cos(a), z=Math.sin(a);
        b.put(r*x,y,r*z,WHITE,x*Math.cos(lat),Math.sin(lat),z*Math.cos(lat));
    }

    private void tube(BufferBuilder b,int lane,boolean branch) {
        // Cross section and path coordinates are deformed in the vertex shader, including the fork root.
        grid(compact?4:8,compact?(branch?5:8):(branch?16:24),(u,v) -> vertex(b,v,Math.cos(u*2*Math.PI),Math.sin(u*2*Math.PI),
                lane,branch?1:0,WHITE,0,1,0));
    }

    static void socket(SurfaceVertex b,boolean compact) {
        double[] height={-.20,-.18,-.135,-.115,-.090,-.012,.040,.075,.096,.096};
        double[] radius={ .68, .77,  .79,  .79,  .76,  .76, .75, .71, .70, .625};
        int[] tones={0x30444c,0x788a8c,0x293d46,0x425158,0x697a7d,0x899b9a,0xb0c0b8,0x80908b,0x374945};
        for(int j=0;j<tones.length;j++){
            final int i=j;
            double dr=radius[i+1]-radius[i],dy=height[i+1]-height[i],len=Math.hypot(dr,dy);
            grid(compact?16:48,1,(u,v) -> {
                double a=u*2*Math.PI, x=Math.cos(a), z=Math.sin(a);
                double r=radius[i]+v*dr;
                b.put(r*x,height[i]+v*dy,r*z,tones[i],dy*x/len,-dr/len,dy*z/len);
            });
        }
        // This low retaining bracket is visible behind the chamber through its transparent front.
        grid(compact?16:48,1,(u,v)->b.put(v*.637*Math.cos(u*2*Math.PI),.068,v*.637*Math.sin(u*2*Math.PI),0x233138,0,1,0));
        box(b,-.67,.09,-.64,-.60,.40,-.55,0x647478);
        box(b,.30,.09,-.64,.38,.40,-.55,0x647478);
        box(b,-.67,.35,-.64,.38,.415,-.55,0x9ba8a5);
    }

    private static void box(SurfaceVertex b,double x0,double y0,double z0,double x1,double y1,double z1,int color) {
        for(int axis=0;axis<3;axis++) for(int side=0;side<2;side++){
            final int d=axis, sign=side==0?-1:1;
            double[] lo={x0,y0,z0}, hi={x1,y1,z1};
            grid(1,1,(u,v)->{
                double[] xyz=lo.clone();
                int a=(d+1)%3, c=(d+2)%3;
                xyz[d]=sign>0?hi[d]:lo[d]; xyz[a]+=u*(hi[a]-lo[a]); xyz[c]+=v*(hi[c]-lo[c]);
                b.put(xyz[0],xyz[1],xyz[2],color,d==0?sign:0,d==1?sign:0,d==2?sign:0);
            });
        }
    }

    @Override public void close(){socket.close();nucleus.close();strands.close();glass.close();cylinder.close();}
}
