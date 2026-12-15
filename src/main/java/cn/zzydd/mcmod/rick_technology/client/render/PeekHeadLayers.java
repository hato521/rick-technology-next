package cn.zzydd.mcmod.rick_technology.client.render;

import cn.zzydd.mcmod.rick_technology.client.peek.PeekHeadRenderer;
import cn.zzydd.mcmod.rick_technology.entity.PortalPeekHead;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.HttpTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.ForgeHooksClient;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** Opaque corners in model coordinates (left, up, forward). Sample immutable profiles once per
 * texture; a transparent hat is not a physical back surface when choosing the fluid attachment. */
final class PeekHeadLayers {
    record Layer(Vec3[] points, List<Vec3[]> patches, boolean solidCube) {}
    static final Layer BASE = cube(.25);
    private static final Layer HAT = cube(4.5/16);
    private static final Layer ARMOR = cube(5.0/16);
    private static final Layer UNKNOWN = new Layer(ARMOR.points(), List.of(), false);
    private static final Layer EMPTY = new Layer(new Vec3[0], List.of(), false);
    private static final Map<AbstractTexture,Layer> skins = new WeakHashMap<>(), armor = new WeakHashMap<>();

    private PeekHeadLayers() {}

    static Layer hat(PortalPeekHead head) {
        return head.showsHat() ? get(PeekHeadRenderer.skin(head),true) : EMPTY;
    }

    static Layer helmet(PortalPeekHead head) {
        ItemStack stack=head.getItemBySlot(EquipmentSlot.HEAD);
        if(stack.isEmpty()) return EMPTY;
        if(!(stack.getItem() instanceof ArmorItem item)) return UNKNOWN;
        ResourceLocation material=ResourceLocation.tryParse(item.getMaterial().getName());
        if(material==null)return UNKNOWN;
        String path=material.getNamespace()+":textures/models/armor/"+material.getPath()+"_layer_1.png";
        ResourceLocation texture=ResourceLocation.tryParse(ForgeHooksClient.getArmorTexture(head,stack,path,EquipmentSlot.HEAD,null));
        return texture==null ? UNKNOWN : get(texture,false);
    }

    public static void uploaded(HttpTexture texture,NativeImage pixels) {
        // HttpTexture uploads on the render thread, before disposing its processed skin image.
        skins.put(texture,read(pixels,true));
    }

    static void reload() {
        // Downloaded account skins keep their processed alpha samples. Resource-pack textures
        // and armour can change in place while the TextureManager retains the same objects.
        skins.keySet().removeIf(texture -> !(texture instanceof HttpTexture));
        armor.clear();
    }

    private static Layer get(ResourceLocation id,boolean hat) {
        var mc=Minecraft.getInstance();
        AbstractTexture texture=mc.getTextureManager().getTexture(id,null);
        if(texture==null) return hat?EMPTY:UNKNOWN;
        Map<AbstractTexture,Layer> cache=hat?skins:armor;
        Layer found=cache.get(texture);
        if(found!=null)return found;
        Layer points=hat?EMPTY:UNKNOWN;
        if(texture instanceof DynamicTexture dynamic && dynamic.getPixels()!=null) points=read(dynamic.getPixels(),hat);
        else if(!(texture instanceof HttpTexture)){
            var resource=mc.getResourceManager().getResource(id);
            if(resource.isPresent())try(var input=resource.get().open(); var image=NativeImage.read(input)){
                points=read(image,hat);
            }catch(IOException ignored){ /* Non-image or custom materials retain the standard enclosing layer. */ }
        }
        cache.put(texture,points);
        return points;
    }

    private static Layer cube(double half) {
        List<Vec3> corners=new ArrayList<>(8);
        for(int x:new int[]{-1,1})for(int y:new int[]{-1,1})for(int z:new int[]{-1,1})
            corners.add(new Vec3(x*half,y*half,z*half));
        Vec3[] points=corners.toArray(Vec3[]::new);
        return new Layer(points,Collections.singletonList(points),true);
    }

    // Offsets and winding of the six faces of ModelPart.Cube. The outer skin starts 32 pixels
    // to the right of the head. Vanilla helmets use the base head UVs on a 64x32 texture.
    private static final int[] U={0,8,16,24,8,16};
    private static final int[] V={8,8,8,8,0,0};
    private static Layer read(NativeImage image,boolean hat) {
        if(image.getWidth()<64 || image.getHeight()<(hat?64:32))return hat?EMPTY:UNKNOWN;
        var points=new HashSet<Vec3>();
        var patches=new ArrayList<Vec3[]>();
        double half=hat?4.5/16:5.0/16;
        int opaque=0;
        for(int face=0;face<6;face++) {
            int[] rows=new int[8];
            for(int y=0;y<8;y++) for(int x=0;x<8;x++){
                    int px=(int)((U[face]+(hat?32:0)+x+.5)*image.getWidth()/64);
                    int py=(int)((V[face]+y+.5)*image.getHeight()/(hat?64:32));
                    if((image.getPixelRGBA(px,py)>>>24)>=26) { rows[y]|=1<<x; opaque++; }
            }
            // Join adjacent opaque texels into rectangles. Open helmet visors and transparent
            // skin pixels must not leave head-shaped holes in the liquid behind them.
            for(int y=0;y<8;y++) while(rows[y]!=0) {
                int x=Integer.numberOfTrailingZeros(rows[y]);
                int width=Integer.numberOfTrailingZeros(~(rows[y]>>x));
                int bits=((1<<width)-1)<<x, end=y+1;
                while(end<8 && (rows[end]&bits)==bits)end++;
                for(int row=y;row<end;row++)rows[row]&=~bits;
                double x0=x*.25-1,x1=(x+width)*.25-1,y0=y*.25-1,y1=end*.25-1;
                Vec3[] patch={point(face,x0,y0).scale(half),point(face,x1,y0).scale(half),
                        point(face,x1,y1).scale(half),point(face,x0,y1).scale(half)};
                Collections.addAll(points,patch);
                patches.add(patch);
            }
        }
        if(opaque==0)return EMPTY;
        if(opaque==6*8*8)return hat?HAT:ARMOR;
        return new Layer(points.toArray(Vec3[]::new),List.copyOf(patches),false);
    }

    private static Vec3 point(int face,double u,double v){
        return switch(face){
            case 0 -> new Vec3(-1,-v,u);
            case 1 -> new Vec3(u,-v,1);
            case 2 -> new Vec3(1,-v,-u);
            case 3 -> new Vec3(-u,-v,-1);
            case 4 -> new Vec3(u,1,v);
            default -> new Vec3(u,-1,v);
        };
    }
}
