package cn.zzydd.mcmod.rick_technology.client.screen;

import cn.zzydd.mcmod.rick_technology.block.entity.CabinetView;
import cn.zzydd.mcmod.rick_technology.client.gun.CabinetSample;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem;
import cn.zzydd.mcmod.rick_technology.menu.CabinetStorageMenu;
import cn.zzydd.mcmod.rick_technology.registry.ModItems;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

import static cn.zzydd.mcmod.rick_technology.menu.CabinetStorageMenu.*;

/** 左侧只看柜中实物，右侧都是原生槽。离开槽后保留最后查看的位置，实际物品仍逐次从菜单读取。 */
public final class CabinetStorageScreen extends AbstractContainerScreen<CabinetStorageMenu> {
    private static final int LIME=0xff97ffb6,CYAN=0xff84ddef,INK=0xfff4fbff,NOTE=0xffaecace;
    private GlassControls.Action exchange,arrange,previous,next;
    private int selected;
    public CabinetStorageScreen(CabinetStorageMenu menu,Inventory inv,Component title){
        super(menu,inv,title);
        imageWidth=304;imageHeight=207;
    }
    private Component label(String part){return Component.translatable("gui.rick_technology.cabinet_"+part);}
    private void submit(int button){
        if(minecraft.player!=null && minecraft.gameMode!=null && minecraft.player.containerMenu==menu && menu.getCarried().isEmpty())
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId,button);
    }
    @Override protected void init(){
        super.init();
        int x=leftPos,y=topPos;
        exchange=addRenderableWidget(GlassControls.button(x+173,y+7,57,17,label("swap"),b->submit(EXCHANGE)));
        arrange=addRenderableWidget(GlassControls.button(x+234,y+7,59,17,label("place"),b->submit(ARRANGE)));
        if(menu.pageCount()>1){
            previous=addRenderableWidget(GlassControls.button(x+229,y+33,18,15,Component.literal("‹"),b->submit(PREV)));
            next=addRenderableWidget(GlassControls.button(x+275,y+33,18,15,Component.literal("›"),b->submit(NEXT)));
        }
    }
    @Override public void render(GuiGraphics g,int mx,int my,float delta){
        if(!ConsoleAppearance.glass())renderBackground(g);
        var player=minecraft.player;
        boolean free=menu.getCarried().isEmpty();
        boolean green=player!=null && (player.getMainHandItem().is(ModItems.RICK_PORTAL_GUN.get()) ||
                player.getOffhandItem().is(ModItems.RICK_PORTAL_GUN.get()));
        exchange.active=free && green;
        if(!green && exchange.getTooltip()==null)exchange.setTooltip(Tooltip.create(Component.translatable("message.rick_technology.cabinet_requires_green")));
        else if(green && exchange.getTooltip()!=null)exchange.setTooltip(null);
        arrange.active=free && player!=null && player.mayBuild();
        if(previous!=null){previous.active=free && menu.page>0;next.active=free && menu.page+1<menu.pageCount();}
        super.render(g,mx,my,delta);
        renderTooltip(g,mx,my);
    }
    @Override protected void renderLabels(GuiGraphics g,int mx,int my){}
    @Override protected void renderBg(GuiGraphics g,float delta,int mx,int my){
        int x=leftPos,y=topPos,w=imageWidth,h=imageHeight;
        boolean glass=GlassControls.standalone(g,x,y,w,h,LIME);
        if(!glass){
            g.fill(x,y,x+w,y+h,PortalConsole.FRAME);
            g.fill(x+2,y+2,x+w-2,y+h-2,PortalConsole.PANEL);
            g.renderOutline(x+2,y+2,w-4,h-4,PortalConsole.EDGE);
        }
        g.fill(x+12,y+10,x+15,y+21,LIME);
        g.drawString(font,title,x+21,y+12,INK);
        g.fill(x+10,y+29,x+w-10,y+30,0x606ba1aa);
        g.drawString(font,label("store"),x+X,y+37,INK);
        var counter=menu.occupied()+" / "+menu.capacity;
        g.drawString(font,counter,x+X+font.width(label("store"))+8,y+37,menu.occupied()>menu.capacity?0xffffb067:LIME);
        if(menu.pageCount()>1)g.drawCenteredString(font,Integer.toString(menu.page+1),x+261,y+37,NOTE);
        g.drawString(font,playerInventoryTitle,x+X,y+97,NOTE);
        if(glass)GlassControls.sockets(g,x,y,menu.slots,menu.count);
        for(int i=0;i<menu.slots.size();i++){
            var slot=menu.getSlot(i);
            int sx=x+slot.x,sy=y+slot.y;
            if(!glass){
                g.fill(sx-1,sy-1,sx+17,sy+17,PortalConsole.INSET);
                g.renderOutline(sx-1,sy-1,18,18,i<menu.count?0xbb719ba1:0x803c6675);
            }
            if(i<menu.count){
                if(isHovering(slot.x,slot.y,16,16,mx,my))selected=i;
                if(menu.readOnly(i)){
                    g.renderOutline(sx-1,sy-1,18,18,0xffffb067);
                    if(!slot.hasItem())g.drawCenteredString(font,"–",sx+8,sy+4,0xffffb067);
                }else if(!slot.hasItem())g.drawCenteredString(font,"+",sx+8,sy+4,0xff64818a);
            }
        }
        if(!menu.getSlot(selected).hasItem())for(int i=0;i<menu.count;i++)if(menu.getSlot(i).hasItem()){selected=i;break;}
        var current=menu.getSlot(selected);
        if(current.hasItem())g.renderOutline(x+current.x-1,y+current.y-1,18,18,menu.readOnly(selected)?0xffffb067:LIME);
        preview(g,x+11,y+37,current.getItem(),glass);
    }
    private void preview(GuiGraphics g,int x,int y,ItemStack stack,boolean glass){
        int w=102,h=160,cx=x+w/2;
        if(glass)GlassControls.surface(g,x,y,w,h,9,0x849ac7c4,0xc01a3940,0xca091c28);
        else{
            g.fillGradient(x,y,x+w,y+h,0xff16323b,PortalConsole.INSET);
            g.renderOutline(x,y,w,h,PortalConsole.EDGE);
        }
        var view=CabinetView.of(stack,false);
        if(view==null){
            g.drawCenteredString(font,label(stack.isEmpty()?"empty":"missing"),cx,y+68,NOTE);
            if(stack.isEmpty())g.drawCenteredString(font,label("accepts"),cx,y+86,NOTE);
            return;
        }
        int accent=view.shell()?CYAN:LIME;
        var heading=Component.literal("#"+(menu.page*PAGE+selected+1)+"  ").append(label(view.shell()?"shell":"whole"));
        g.drawCenteredString(font,heading,cx,y+10,accent);
        var sample=CabinetSample.of(view);
        if(sample.available()){
            var pose=g.pose();
            pose.pushPose();
            g.enableScissor(x+3,y+25,x+w-3,y+96);
            try{
                pose.translate(cx,y+59,130);
                pose.scale(1,-1,1);
                sample.draw(pose,g.bufferSource(),LightTexture.FULL_BRIGHT,91,66,110,9,-13,false);
                g.flush();
            } finally {g.disableScissor();pose.popPose();}
        }else g.drawCenteredString(font,"×",cx,y+53,NOTE);
        String name=GunCabinetScreen.name(view).getString();
        if(font.width(name)>w-10)name=font.plainSubstrByWidth(name,w-18)+"…";
        g.drawCenteredString(font,name,cx,y+99,INK);
        g.fill(x+8,y+113,x+w-8,y+114,0x576ba1aa);
        if(stack.getItem() instanceof PortalGunItem gun){
            gauge(g,x+9,y+121,"FE",PortalGunData.energy(stack),gun.tier().defaultEnergyCapacity(),CYAN);
            gauge(g,x+9,y+140,"LIQ",PortalGunData.fluid(stack),gun.tier().defaultFuelCapacity(),LIME);
        }else g.drawCenteredString(font,label("spare"),cx,y+131,NOTE);
    }
    private void gauge(GuiGraphics g,int x,int y,String kind,int amount,int max,int color){
        String value=Integer.toString(amount);
        g.drawString(font,kind,x,y,NOTE);
        g.drawString(font,value,x+84-font.width(value),y,INK);
        g.fill(x,y+11,x+84,y+13,0xff30454c);
        int length=(int)Math.min(84,84L*amount/Math.max(1,max));
        if(length>0)g.fill(x,y+11,x+length,y+13,color);
    }
}
