package cn.zzydd.mcmod.rick_technology.client.screen;

import cn.zzydd.mcmod.rick_technology.client.gun.CabinetSample;
import cn.zzydd.mcmod.rick_technology.menu.GunCabinetMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.network.chat.Component;
import cn.zzydd.mcmod.rick_technology.block.entity.CabinetView;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;

import java.util.ArrayList;
import java.util.List;

/** 只有点击才交换实物外壳。翻页、陈列和预览均不写入枪栈。 */
public final class GunCabinetScreen extends AbstractContainerScreen<GunCabinetMenu> {
    private static final int LIME=0xff93f8ac, WHITE=0xffeef9f8, MUTED=0xffb1ccce;
    private final List<SampleButton> buttons=new ArrayList<>();
    private final List<GlassControls.Action> slots=new ArrayList<>();
    private boolean submitted,large;
    private int slot,previewY,previewH;

    public GunCabinetScreen(GunCabinetMenu menu,Inventory inventory,Component title) {
        super(menu,inventory,title);
        slot=menu.selected();
    }
    @Override protected void init() {
        imageWidth=Math.min(418,width-16);
        imageHeight=Math.min(290,height-14);
        // 卡片跟随实物数量，只有一件时放宽，空柜单独给出存入入口。
        large=menu.total()<=2;
        if(large)imageHeight=Math.min(236,imageHeight);
        super.init();
        buttons.clear();slots.clear();
        int x=leftPos+11,w=imageWidth-22,y=topPos+27;
        addRenderableWidget(GlassControls.button(leftPos+imageWidth-66,topPos+4,56,16,
                Component.translatable("gui.rick_technology.cabinet_store"),b->submit(GunCabinetMenu.STORAGE)));
        if(menu.editing()){
            int n=menu.positions();
            for(int i=0;i<n;i++){
                int target=i;
                var button=GlassControls.button(x+i*w/n,y,(i+1)*w/n-i*w/n-2,17,positionName(i),
                        b->slot=target);
                button.setTooltip(Tooltip.create(Component.translatable("gui.rick_technology.cabinet_position",
                        positionName(i),name(menu.displayed(i)))));
                slots.add(addRenderableWidget(button));
            }
            y+=20;
        }
        previewY=y;
        previewH=large?0:Math.max(45,(imageHeight-(previewY-topPos)-33)*37/100);
        y+=large?5:previewH+5;
        int columns=large?Math.max(1,menu.total()):5;
        int lines=large?1:3;
        int cellH=(topPos+imageHeight-28-y)/lines;
        for(int i=0;i<menu.models().size();i++){
            int col=i%columns;
            var item=new SampleButton(i,x+w*col/columns,y+cellH*(i/columns),
                    w*(col+1)/columns-w*col/columns-3,cellH-3,menu.models().get(i));
            buttons.add(addRenderableWidget(item));
        }
        int footer=topPos+imageHeight-24;
        if(menu.pageCount()>1){
            addRenderableWidget(GlassControls.button(x,footer,24,18,Component.literal("‹"),
                    b->submit(GunCabinetMenu.PREVIOUS+slot*2))).active=menu.pageIndex()>0;
            addRenderableWidget(GlassControls.button(x+w-24,footer,24,18,Component.literal("›"),
                    b->submit(GunCabinetMenu.NEXT+slot*2))).active=menu.pageIndex()+1<menu.pageCount();
        }
        if(menu.editing() && menu.total()>0){
            var reset=Component.translatable("gui.rick_technology.cabinet_auto");
            int bw=Math.min(w-65,Math.max(68,font.width(reset)+16));
            addRenderableWidget(GlassControls.button(leftPos+(imageWidth-bw)/2,footer,bw,18,reset,
                    b->submit(slot*GunCabinetMenu.STRIDE+GunCabinetMenu.PAGE_SIZE)));
        }
    }
    private Component positionName(int index) {
        boolean wide=menu.positions()%3==0;
        String key=wide?switch (index%3){case 0->"wide";case 1->"left";default->"right";}
                       :index%2==0?"top":"bottom";
        var side=Component.translatable("gui.rick_technology.cabinet_"+key);
        if(menu.positions()<4)return side;
        return Component.literal((index/(wide?3:2)+1)+"·").append(side);
    }
    static Component name(CabinetView view) {
        var id=view==null?null:view.model();
        return id==null ? Component.translatable("gui.rick_technology.cabinet_empty")
                :Component.translatableWithFallback(id.toLanguageKey("gun_model"),id.getPath());
    }
    private void submit(int action) {
        if(submitted || minecraft.gameMode==null || minecraft.player==null || minecraft.player.containerMenu!=menu)return;
        submitted=true;
        minecraft.gameMode.handleInventoryButtonClick(menu.containerId,action);
    }
    @Override protected void renderLabels(GuiGraphics g,int mx,int my) {}
    @Override protected void renderBg(GuiGraphics g,float dt,int mx,int my) {
        int x=leftPos,y=topPos,w=imageWidth,h=imageHeight;
        if (!GlassControls.standalone(g,x,y,w,h,LIME)) {
            g.fill(x,y,x+w,y+h,PortalConsole.FRAME);
            g.fill(x+2,y+2,x+w-2,y+h-2,PortalConsole.PANEL);
            g.renderOutline(x+2,y+2,w-4,h-4,PortalConsole.EDGE);
        }
        g.fill(x+12,y+8,x+15,y+18,LIME);
        g.drawString(font,title,x+21,y+9,WHITE,true);
        String page=menu.pageCount()>1?(menu.pageIndex()+1)+" / "+menu.pageCount():"";
        g.drawString(font,page,x+w-74-font.width(page),y+9,MUTED,false);
        g.fill(x+10,y+22,x+w-10,y+23,0x506ba1aa);
        if(menu.total()==0){
            g.drawCenteredString(font,Component.translatable(menu.editing()?"gui.rick_technology.cabinet_nothing":
                    "gui.rick_technology.cabinet_need"),x+w/2,y+h/2-5,WHITE);
            g.drawCenteredString(font,Component.translatable("gui.rick_technology.cabinet_add"),x+w/2,y+h/2+13,MUTED);
            return;
        }
        if(!menu.editing()){
            var hint=Component.translatable("gui.rick_technology.cabinet_hint");
            int limit=w-(menu.pageCount()>1?78:20);
            drawName(g,hint,x+(w-Math.min(limit,font.width(hint)))/2,y+h-19,limit,WHITE);
        }
        if(large)return;
        SampleButton selected=null,hovered=null;
        for(var b:buttons){
            if(b.isMouseOver(mx,my) || b.isFocused() && minecraft.getLastInputType().isKeyboard())hovered=b;
            if(b.isCurrent())selected=b;
        }
        var active=hovered!=null?hovered:selected!=null?selected:buttons.get(0);
        int l=x+11,pw=w-24;
        face(g,l,previewY,pw,previewH,false,false);
        int split=l+pw*49/100;
        preview(g,active.model,l+3,previewY+2,split-l-5,previewH-4,hovered!=null?active.turn(mx):-12,false);
        int mid=previewY+previewH/2;
        drawName(g,active.getMessage(),split,mid-11,pw/2-6,WHITE);
        var type=active.present()?active.isCurrent()?currentLabel():
                active.kind():
                Component.translatable("gui.rick_technology.cabinet_missing");
        drawName(g,type,split,mid+4,pw/2-6,active.isCurrent()?LIME:MUTED);
    }
    private void drawName(GuiGraphics g,Component label,int x,int y,int w,int color){
        String s=label.getString();
        if(font.width(s)>w)s=font.plainSubstrByWidth(s,w-9)+"…";
        g.drawString(font,s,x,y,color,true);
    }
    private Component currentLabel(){
        return Component.translatable(menu.editing()?"gui.rick_technology.cabinet_placed":"gui.rick_technology.cabinet_current");
    }
    @Override public void render(GuiGraphics g,int mx,int my,float delta) {
        if(!ConsoleAppearance.glass())renderBackground(g);
        for(int i=0;i<slots.size();i++){
            var button=slots.get(i);
            boolean active=slot==i;
            button.accent(LIME,active);
            button.setFGColor(active?LIME:WHITE);
        }
        super.render(g,mx,my,delta);
        renderTooltip(g,mx,my);
    }
    private void face(GuiGraphics g,int x,int y,int w,int h,boolean hot,boolean current) {
        int edge=current?LIME:hot?0xff93ecff:PortalConsole.EDGE;
        if(ConsoleAppearance.glass())
            GlassControls.surface(g,x,y,w,h,Math.min(9,h/4),current?0xd596ffb1:hot?0xc395edff:0x65bad4d9,
                    hot?0xb61b414b:0xd00e2430,0xc00f1c25);
        else{
            g.fillGradient(x,y,x+w,y+h,hot?0xff214451:0xff142c34,PortalConsole.INSET);
            g.renderOutline(x,y,w,h,edge);
        }
    }

    private final class SampleButton extends Button {
        private final CabinetView model;
        private final int number,cell;
        private final GlassControls.Hover sheen=new GlassControls.Hover();
        SampleButton(int i,int x,int y,int w,int h,CabinetView id) {
            super(x,y,w,h,name(id),b->submit(slot*GunCabinetMenu.STRIDE+i),DEFAULT_NARRATION);
            number=menu.pageIndex()*GunCabinetMenu.PAGE_SIZE+i+1;
            cell=menu.cellNumber(i);
            model=id;
            refresh();
        }
        boolean isCurrent(){return menu.current(slot,number,model);}
        boolean present(){return CabinetSample.of(model).available();}
        Component kind(){return Component.literal("#"+cell+"  ").append(Component.translatable(model.shell()?"gui.rick_technology.cabinet_shell":"gui.rick_technology.cabinet_whole"));}
        float turn(int mx){return Mth.clamp((mx-getX())/(float)getWidth()*48-24,-24,24);}
        void refresh(){
            active=present();
            setTooltip(!active ? Tooltip.create(Component.translatable("gui.rick_technology.cabinet_unavailable",model.model().toString()))
                    :!large || font.width(getMessage())>imageWidth/2-18 ? Tooltip.create(getMessage().copy().append(" · ").append(kind())) : null);
        }
        @Override protected void renderWidget(GuiGraphics g,int mx,int my,float dt) {
            if(active!=present())refresh();
            int x=getX(),y=getY(),w=getWidth(),h=getHeight();
            boolean hot=isHoveredOrFocused()&&active,current=isCurrent();
            if(ConsoleAppearance.glass() && (hot||current)) {
                sheen.draw(g,x,y,w,h,hot,active,LIME);
                face(g,x+1,y+1,w-2,h-2,hot,current);
            } else face(g,x,y,w,h,hot,current);
            if(large) {
                int space=w-16-(current?font.width(currentLabel())+4:0);
                g.drawString(font,space>=font.width(kind())?kind():Component.literal("#"+cell),x+8,y+8,model.shell()?MUTED:LIME,false);
                if(current)g.drawString(font,currentLabel(),x+w-8-font.width(currentLabel()),y+8,LIME,true);
                preview(g,model,x+4,y+21,w-8,h-53,hot?turn(mx):-13,false);
                // 换壳页只保留手持同款文字与卡片边框。展位选择仍用陈列页原来的标识。
                if(menu.editing()){
                    int cx=x+w/2;
                    g.fill(x+9,y+h-27,x+w-9,y+h-26,0x83678e8f);
                    g.fill(cx-11,y+h-27,cx+11,y+h-26,current?LIME:PortalConsole.EDGE);
                }
                drawName(g,getMessage(),x+Math.max(8,(w-font.width(getMessage()))/2),y+h-18,w-16,hot?LIME:WHITE);
            } else {
                String label=Integer.toString(cell);
                int badge=Math.min(w/2,Math.max(11,font.width(label)+4));
                g.drawString(font,font.plainSubstrByWidth(label,badge-2),x+3,y+3,current?LIME:MUTED,false);
                preview(g,model,x+badge,y+2,w-badge-3,h-5,-12,true);
                if(menu.editing() && current)g.fill(x+3,y+h-4,x+w-3,y+h-2,LIME);
            }
        }
    }

    private void preview(GuiGraphics g,CabinetView id,int x,int y,int w,int h,float turn,boolean compact) {
        var sample=CabinetSample.of(id);
        if(!sample.available()){
            g.drawCenteredString(font,"×",x+w/2,y+h/2-4,MUTED);
            return;
        }
        var pose=g.pose();
        g.enableScissor(x,y,x+w,y+h);
        pose.pushPose();
        try {
            pose.translate(x+w*.5,y+h*.5,160);
            pose.scale(1,-1,1);
            sample.draw(pose,g.bufferSource(),LightTexture.FULL_BRIGHT,w-2,h-2,160,compact?8:10,turn,compact);
            g.flush();
        } finally {pose.popPose();g.disableScissor();}
    }
}
