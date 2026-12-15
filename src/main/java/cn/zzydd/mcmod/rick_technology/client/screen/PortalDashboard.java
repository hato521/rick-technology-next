package cn.zzydd.mcmod.rick_technology.client.screen;

import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import net.minecraft.Util;
import net.minecraft.client.gui.*;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import java.util.List;
import java.util.function.*;

/** The height and numerals are authoritative balances. Bubbles and highlights are local decoration. */
public final class PortalDashboard {
    public static final int TUBE_WIDTH=23, POWER_WIDTH=17;
    public record Extras(int reserve,int capacity,int heat,int lockSeconds,List<ItemStack> modules) {
        public static final Extras EMPTY=new Extras(0,0,0,0,List.of());
    }
    private final PortalConsole frame;
    private final PortalGunTier tier;
    private final IntSupplier fluid, energy;
    /** Optional client decoration. The extension owns its eligibility, animation and tooltip. */
    public interface Layer {
        void draw(PortalDashboard panel, GuiGraphics graphics, Font font, long millis);
        default int auxiliaryMeterWidth(){return 0;}
        default Component tooltip(PortalDashboard panel, int mouseX, int mouseY) { return null; }
    }
    private final java.util.List<Layer> layers=new java.util.ArrayList<>();
    private int auxiliaryWidth;
    private Supplier<Extras> extras=()->Extras.EMPTY;
    private Extras snapshot=Extras.EMPTY;
    private int ordinary, fe;
    private int formattedFe=-1;
    private String energyText="";
    private float liquid=-1, charge=-1;
    private long previous;
    PortalDashboard(PortalConsole frame,PortalGunTier tier,IntSupplier fluid,IntSupplier energy){
        this.frame=frame;this.tier=tier;this.fluid=fluid;this.energy=energy;
    }
    public void extend(Supplier<Extras> values){extras=values;}
    public void addLayer(Layer layer){
        layers.add(java.util.Objects.requireNonNull(layer));
        auxiliaryWidth=Math.max(auxiliaryWidth,layer.auxiliaryMeterWidth());
    }
    public Extras readings(){return snapshot;}
    public int fluid(){return ordinary;}
    public int fluidCapacity(){return tier.defaultFuelCapacity();}
    public int right(){return frame.left+frame.rail;}
    public int auxiliaryX(){return powerX()+POWER_WIDTH+meterGap();}
    public int switchX(){return frame.left+6;}
    public int switchY(){return frame.top+frame.height-19;}
    public int switchWidth(){return frame.rail-8;}
    public int top(){return frame.top+frame.height-103;}
    public int tubeX(){return frame.left+9;}
    public int powerX(){
        return auxiliaryWidth>0?tubeX()+TUBE_WIDTH+meterGap():frame.left+frame.rail/2+3;
    }
    private int meterGap(){
        return Math.max(0,(right()-4-tubeX()-TUBE_WIDTH-POWER_WIDTH-auxiliaryWidth)/2);
    }
    private int slotSize(){return Math.min(18,(frame.rail-8)/6);}
    private int slotsX(){return frame.left+3+(frame.rail-6*slotSize())/2;}
    private int fluidColor(){return switch(tier){case PROTOTYPE->0xFF339EED;case RICK->0xFF60D948;case EVIL_MORTY->0xFFFFC52E;};}

    void draw(GuiGraphics g,Font font) {
        long now=Util.getMillis();
        ordinary=Math.max(0,fluid.getAsInt());fe=Math.max(0,energy.getAsInt());snapshot=extras.get();
        float blend=previous==0?1:1-(float)Math.exp(-Math.min(300,now-previous)/85.0);
        previous=now;
        float f=Mth.clamp(ordinary/(float)Math.max(1,tier.defaultFuelCapacity()),0,1);
        float e=Mth.clamp(fe/(float)Math.max(1,tier.defaultEnergyCapacity()),0,1);
        liquid=liquid<0?f:Mth.lerp(blend,liquid,f);charge=charge<0?e:Mth.lerp(blend,charge,e);
        int y=top(), x=tubeX(), bottom=y+39, power=powerX();
        // Only the occupied instrument area gets a tinted backing; an empty module bay is transparent.
        boolean glass=ConsoleAppearance.glass();
        if(glass){
            int housingHeight=snapshot.modules().isEmpty()?70:frame.top+frame.height-y-4;
            GlassControls.surface(g,frame.left+4,y-4,frame.rail-4,housingHeight,7,
                    0x7f91aab0,0x8c253b43,0x9814212c);
            GlassControls.surface(g,x,y,TUBE_WIDTH,40,5,0xb0b4d1d5,0xde152a32,0xdf18282f);
        }else ClassicConsole.reservoir(g,frame,x,y,bottom);
        int height=Math.round(34*liquid),surface=bottom-2-height;
        if(height>0){
            if(glass){
                int deep=net.minecraft.util.FastColor.ARGB32.lerp(.68f,fluidColor(),0xff0a2630);
                GlassControls.surface(g,x+2,surface,19,height,Math.min(3,height/2f),0x65e5fffa,fluidColor(),deep);
            }else g.fillGradient(x+2,surface,x+21,bottom-2,fluidColor(),0xff183e36);
            for(int dx=0;dx<19;dx++) {
                int crest=Mth.clamp(surface+(int)Math.round(1.4*Math.sin(now/230.0+dx*.43)),y+2,bottom-3);
                g.fill(x+2+dx,crest,x+3+dx,crest+1,0xFFE0FFE4);
            }
            for(int i=0;i<4;i++){
                int by=bottom-4-(int)((now/(70+i*13)+i*7)%34);
                if(by>surface+2 && by<bottom-3)g.fill(x+4+i*4,by,x+6+i*4,by+2,0xC8DFFFDD);
            }
        }
        g.fill(x+3,y+4,x+4,bottom-5,glass?0x70e1f5f6:0x6be1f5f6);
        // Compatibility for existing screen providers that only registered the original readings.
        if(layers.isEmpty() && snapshot.reserve()>0 && snapshot.capacity()>0) {
            int rim=Math.max(1,Math.round(37*Mth.clamp(snapshot.reserve()/(float)snapshot.capacity(),0,1)));
            g.fill(x,bottom-rim,x+2,bottom,0xFFEDFFF5);g.fill(x+21,bottom-rim,x+23,bottom,0xFFEDFFF5);
        }
        if(glass)GlassControls.surface(g,power,y,POWER_WIDTH,40,5,0xae9dbdc4,0xde152a32,0xdf18282f);
        else ClassicConsole.battery(g,power,y,bottom);
        int energyHeight=Math.round(charge*35), heatHeight=Math.round(35*Mth.clamp(snapshot.heat()/10000f,0,1));
        int base=bottom-2;
        if(energyHeight>0) {
            if(glass)GlassControls.surface(g,power+2,base-energyHeight,13,energyHeight,Math.min(3,energyHeight/2f),
                    0x94b9eaf1,0xffa6e5ea,0xff397f99);
            else g.fillGradient(power+2,base-energyHeight,power+15,base,0xff72dff9,0xff297da1);
            int scan=(int)((now/75)%35);
            if(scan<energyHeight)g.fill(power+2,base-scan-1,power+15,base-scan,0xCCB9F2FF);
        }
        for(int i=1;glass && i<4;i++) {
            int tickY=bottom-2-i*9;
            g.fill(x+TUBE_WIDTH-4,tickY,x+TUBE_WIDTH-1,tickY+1,0x8abbdadd);
            g.fill(power+POWER_WIDTH-4,tickY,power+POWER_WIDTH-1,tickY+1,0x8abbdadd);
        }
        if(layers.isEmpty() && (heatHeight>0 || snapshot.lockSeconds()>0)) {
            int h=snapshot.lockSeconds()>0?35:heatHeight;
            g.fillGradient(power+3,base-h,power+12,base,0xFFFA9F54,0xFFE04B43);
        }
        drawMeterText(g,font,Component.translatable("gui.rick_technology.fluid_label").getString(),x,TUBE_WIDTH,bottom+3,PortalConsole.TEXT);
        drawMeterText(g,font,"FE",power,POWER_WIDTH,bottom+3,0xFF8ADAEF);
        var count=Component.translatable("gui.rick_technology.fluid_count",(long)ordinary+snapshot.reserve());
        drawMeterText(g,font,count.getString(),x,TUBE_WIDTH,bottom+14,fluidColor());
        if(formattedFe!=fe) {
            energyText=formatEnergy(fe);
            formattedFe=fe;
        }
        drawMeterText(g,font,energyText,power,POWER_WIDTH,bottom+14,PortalConsole.TEXT);
        if(layers.isEmpty() && (snapshot.lockSeconds()>0 || snapshot.heat()>0)){
            String heat=snapshot.lockSeconds()>0?snapshot.lockSeconds()+"s":snapshot.heat()/100+"%";
            fit(g,font,heat,power+19,y+15,frame.rail-(power-frame.left)-20,0xFFFFA177);
        }
        for(Layer layer:layers) layer.draw(this,g,font,now);
        int size=slotSize(),left=slotsX(),sy=switchY()-size-2;
        for(int i=0;i<Math.min(6,snapshot.modules().size());i++){
            int sx=left+i*size;g.renderOutline(sx,sy,size,size,PortalConsole.EDGE);
            ItemStack stack=snapshot.modules().get(i);
            if(!stack.isEmpty()){
                var pose=g.pose();pose.pushPose();pose.translate(sx+1,sy+1,0);pose.scale((size-2)/16f,(size-2)/16f,1);
                g.renderItem(stack,0,0);pose.popPose();
            }
        }
    }
    static String formatEnergy(int value) {
        if(value<1_000)return Integer.toString(value);
        int places=value<1_000_000?3:6;
        var scaled=java.math.BigDecimal.valueOf(value,places).setScale(2,java.math.RoundingMode.DOWN);
        return scaled.stripTrailingZeros().toPlainString()+(places==3?"K":"M");
    }

    /** Align both rows on the vessel itself. The addon's heat gauge shares these column limits and baseline. */
    public void drawMeterText(GuiGraphics g,Font font,String text,int meterX,int meterWidth,int y,int color){
        double center=meterX+meterWidth*0.5;
        double halfRoom=Math.min(center-(frame.left+4),right()-center);
        double fluidCenter=tubeX()+TUBE_WIDTH*0.5;
        double powerCenter=powerX()+POWER_WIDTH*0.5;
        if(meterX!=tubeX())halfRoom=Math.min(halfRoom,Math.abs(center-fluidCenter)*0.5-1);
        if(meterX!=powerX())halfRoom=Math.min(halfRoom,Math.abs(center-powerCenter)*0.5-1);
        if(auxiliaryWidth>0 && meterX!=auxiliaryX())
            halfRoom=Math.min(halfRoom,(auxiliaryX()+auxiliaryWidth*0.5-center)*0.5-1);

        int advance=Math.max(1,font.width(text));
        double guiScale=net.minecraft.client.Minecraft.getInstance().getWindow().getGuiScale();
        double physicalScale=guiScale*Math.min(1,Math.max(1,2*halfRoom)/advance);
        // Long balances keep even-width strokes whenever one physical pixel per font pixel fits.
        if(physicalScale>=1)physicalScale=Math.floor(physicalScale+1e-6);
        double scale=physicalScale/guiScale;
        double x=Math.round(center*guiScale-(advance-1)*physicalScale*0.5)/guiScale;
        double top=Math.round((y+8*(1-scale))*guiScale)/guiScale;
        var pose=g.pose();pose.pushPose();pose.translate(x,top,0);pose.scale((float)scale,(float)scale,1);
        g.drawString(font,text,0,0,color,false);pose.popPose();
    }

    public static void fit(GuiGraphics g,Font font,String value,int x,int y,int width,int color){
        float scale=Math.min(1f,width/(float)Math.max(1,font.width(value)));
        var pose=g.pose();pose.pushPose();pose.translate(x,y,0);pose.scale(scale,scale,1);g.drawString(font,value,0,0,color,false);pose.popPose();
    }
    public void tooltip(GuiGraphics g,Font font,int mx,int my) {
        for(Layer layer:layers){
            Component text=layer.tooltip(this,mx,my);
            if(text!=null){g.renderTooltip(font,text,mx,my);return;}
        }
        if(my>=top() && my<top()+63 && mx>=switchX() && mx<(auxiliaryWidth>0?auxiliaryX():right())) {
            Component text;
            if(mx<powerX()-2) {
                text=layers.isEmpty() && snapshot.capacity()>0
                        ?Component.translatable("gui.rick_technology.fluid_detail",ordinary,fluidCapacity(),snapshot.reserve(),snapshot.capacity())
                        :Component.translatable("gui.rick_technology.fluid_balance",ordinary,fluidCapacity());
            } else {
                text=layers.isEmpty() && (snapshot.heat()>0 || snapshot.lockSeconds()>0)
                        ?Component.translatable("gui.rick_technology.power_detail",fe,tier.defaultEnergyCapacity(),snapshot.heat()/100,snapshot.lockSeconds())
                        :Component.translatable("gui.rick_technology.energy_balance",fe,tier.defaultEnergyCapacity());
            }
            g.renderTooltip(font,text,mx,my);
        } else {
            int size=slotSize(), row=switchY()-size-2;
            if(my<row||my>=row+size||mx<slotsX())return;
            int i=(mx-slotsX())/size;
            if(i<snapshot.modules().size()&&!snapshot.modules().get(i).isEmpty())g.renderTooltip(font,snapshot.modules().get(i),mx,my);
        }
    }
}
