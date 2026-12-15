package cn.zzydd.mcmod.rick_technology.client.screen;

import cn.zzydd.mcmod.rick_technology.client.api.RickTechnologyClientApi;
import cn.zzydd.mcmod.rick_technology.client.api.PanelScroll;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.Util;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import java.util.*;
import java.util.function.*;

/** Shared shell for the coordinate screen and extension pages, in native scaled GUI pixels. */
@net.minecraftforge.fml.common.Mod.EventBusSubscriber(modid="rick_technology",value=net.minecraftforge.api.distmarker.Dist.CLIENT)
public final class PortalConsole {
    public static final int FRAME=0xFF101B21, PANEL=0xFF203139, INSET=0xFF142329, EDGE=0xFF4E6970,
            GLOW=0xFF82F1A2, TEXT=0xFFE1EFF0, MUTED=0xFFA3BCC0;
    public final int left, top, width, height, rail, bodyX, bodyWidth;
    public final int accent;
    public final PortalDashboard dashboard;
    private final InteractionHand hand;
    private Consumer<Runnable> navigation=Runnable::run;
    private final List<Button> tabs = new ArrayList<>();
    private final List<Runnable> actions = new ArrayList<>();
    private final List<Button> toolbar = new ArrayList<>();
    private final List<Integer> priorities=new ArrayList<>();
    private final List<TabIcon> icons=new ArrayList<>();

    /** Render inside the supplied square in GUI pixels; the tint follows the held gun. */
    @FunctionalInterface
    public interface TabIcon {
        void draw(GuiGraphics graphics,int x,int y,int size,int tint);
        static TabIcon texture(ResourceLocation texture){
            return (g,x,y,size,tint)->{
                boolean blending=org.lwjgl.opengl.GL11.glIsEnabled(org.lwjgl.opengl.GL11.GL_BLEND);
                com.mojang.blaze3d.systems.RenderSystem.enableBlend();
                com.mojang.blaze3d.systems.RenderSystem.defaultBlendFunc();
                try{g.blit(texture,x,y,size,size,0,0,1,1,1,1);}
                finally{if(!blending)com.mojang.blaze3d.systems.RenderSystem.disableBlend();}
            };
        }
    }
    private static final TabIcon HOME=(g,x,y,size,tint)-> {
        int mid=size/2;
        for(int col=0;col<2;col++)for(int row=0;row<2;row++) {
            int left=x+col*(mid+1),top=y+row*(mid+1);
            g.fill(left,top,left+mid,top+mid,tint);
        }
    };
    // Older extensions register a translated caption and may replace it as the selected save changes.
    // The icon follows the registration identity for the lifetime of the menu.
    private static TabIcon registeredIcon(Component label){
        if(label.equals(mainTab()))return HOME;
        if(!(label.getContents() instanceof TranslatableContents tr))return null;
        String[] key=tr.getKey().split("\\.",3);
        if(key.length!=3 || !key[0].equals("gui"))return null;
        var texture=ResourceLocation.tryParse(key[1]+":textures/gui/console_tabs/"+key[2]+".png");
        if(texture==null || Minecraft.getInstance().getResourceManager().getResource(texture).isEmpty())return null;
        return TabIcon.texture(texture);
    }
    private static final Map<net.minecraft.client.gui.screens.Screen,PortalConsole> ACTIVE=new IdentityHashMap<>();
    private final PanelScroll tabScroll = new PanelScroll();
    private final SelectorWheel tabWheel=new SelectorWheel();
    private record SessionMotion(Motion tabs,Motion body){SessionMotion(){this(new Motion(),new Motion());}}
    private static final Map<Screen,SessionMotion> SESSIONS=new WeakHashMap<>();
    private SessionMotion animation=new SessionMotion();
    private Button selectedTab;
    private int contentOffset;
    private int toolsPage;

    // The same gun screen owns its motion when a child opens or returns, including a mid-flight reversal.
    private static final class Motion {
        long opened=-1, start;
        double source, destination;
        boolean initialized;
        double position(long now) {
            double t=Math.max(0,Math.min(1,(now-start)/205.0));
            double u=1-t;
            return destination+(source-destination)*u*u*(1-1.25*t);
        }
        void aim(double index,long now){
            if(!initialized){initialized=true;source=destination=index;start=now;}
            else if(index!=destination){source=position(now);destination=index;start=now;}
            if(opened<0)opened=now;
        }
    }

    public PortalConsole(int screenWidth, int screenHeight, InteractionHand hand, PortalGunTier tier, IntSupplier fluid, IntSupplier energy) {
        this.hand=hand;
        accent=switch(tier){case PROTOTYPE -> 0xFF9ED7FF;case EVIL_MORTY -> 0xFFFFD584;default -> 0xFF9BF1C5;};
        width=Math.min(screenWidth-4,Math.max(ConsoleViewport.MIN_WIDTH,(int)Math.round(screenWidth*ConsoleViewport.WIDTH_FRACTION)));
        height=Math.min(screenHeight-4,Math.max(ConsoleViewport.MIN_HEIGHT,(int)Math.round(screenHeight*ConsoleViewport.HEIGHT_FRACTION)));
        left=(screenWidth-width)/2; top=(screenHeight-height)/2;
        rail=Math.min(130,Math.max(92,width/4)); bodyX=left+rail+7; bodyWidth=width-rail-12;
        dashboard=new PortalDashboard(this,tier,fluid,energy);
    }
    public static PortalConsole open(net.minecraft.client.gui.screens.Screen page,InteractionHand hand,PortalGunTier tier,
                                     IntSupplier fluid,IntSupplier energy) {
        ConsoleViewport.fit(page);
        return new PortalConsole(page.width,page.height,hand,tier,fluid,energy);
    }
    public static void backdrop(GuiGraphics g){
        if(!ConsoleAppearance.glass()){ClassicConsole.backdrop(g);return;}
        GlassMaterial.begin(g);
        g.fillGradient(0,0,g.guiWidth(),g.guiHeight(),0x0e0b141a,0x370b141a);
    }
    static int activeAccent(){
        var frame=ACTIVE.get(Minecraft.getInstance().screen);
        return frame==null?0xFF9BF1C5:frame.accent;
    }

    public Button addTab(Consumer<AbstractWidget> add, Component text, boolean selected, Runnable action) {
        return addTab(add,text,selected,action,text.equals(mainTab())?Integer.MAX_VALUE:0);
    }
    public Button addTab(Consumer<AbstractWidget> add, Component text, boolean selected, Runnable action,int priority) {
        return addTab(add,text,selected,action,priority,registeredIcon(text));
    }
    public Button addTab(Consumer<AbstractWidget> add,Component text,boolean selected,Runnable action,int priority,TabIcon icon) {
        var b=new Button(left+5,top+29,rail-6,18,text,ignored -> navigation.accept(action),supplier -> supplier.get()) {
            private float hover;
            private long lastHoverFrame;
            @Override protected void renderWidget(GuiGraphics g,int mx,int my,float dt) {
                if(!ConsoleAppearance.glass()){ClassicConsole.tab(g,Minecraft.getInstance().font,this,selected);return;}
                long now=Util.getMillis();
                float blend=1-(float)Math.exp(-Math.min(190,now-lastHoverFrame)/48.0);lastHoverFrame=now;
                boolean hot=isHovered() || isFocused() && Minecraft.getInstance().getLastInputType().isKeyboard();
                hover+=((active&&hot?1:0)-hover)*blend;
                if(!selected && hover>.01f)
                    GlassMaterial.panelOpacity(g,getX(),getY(),getWidth(),height,8,accent,.68f,hover);
                var font=Minecraft.getInstance().font;
                int x=getX()+6,y=getY()+height/2;
                if(icon!=null)icon.draw(g,x,y-6,13,accent);
                else g.fill(x+4,y-1,x+7,y+2,accent);
                g.drawString(font,font.plainSubstrByWidth(getMessage().getString(),getWidth()-26),x+17,y-4,selected?0xfff3fcff:TEXT,true);
            }
        };
        int i=0;while(i<priorities.size() && priorities.get(i)>=priority)i++;
        priorities.add(i,priority);tabs.add(i,b);actions.add(i,action);icons.add(i,icon);if(selected)selectedTab=b;
        add.accept(b);arrangeTabs();
        if(selected)revealTab(i);
        return b;
    }
    public void copyTabsFrom(PortalConsole parent, Consumer<AbstractWidget> add, Component selected) {
        animation=parent.animation;
        for(int i=0;i<parent.tabs.size();i++) {
            var label=parent.tabs.get(i).getMessage();
            addTab(add,label,label.equals(selected),parent.actions.get(i),parent.priorities.get(i),parent.icons.get(i));
        }
    }
    private void arrangeTabs() {
        int room=Math.max(3,(height-136)/20);
        tabScroll.layout(left+rail+1,top+29,room*20-2,tabs.size(),room);
        int tabOffset=tabScroll.offset();
        for(int i=0;i<tabs.size();i++){
            Button b=tabs.get(i); b.visible=i>=tabOffset&&i<tabOffset+room;
            b.setY(top+29+(i-tabOffset)*20+tabScroll.bounce());b.setWidth(rail-(tabs.size()>room?11:6));
        }
    }
    public boolean scroll(double x,double y,double delta){
        int room=Math.max(3,(height-136)/20);
        boolean over=x>=left && x<bodyX-2 && y>=top+29 && y<top+29+room*20;
        int steps=tabWheel.steps(over?this:null,delta);
        if(!over || delta==0)return false;
        if(steps==0 || tabScroll.dragging())return true;
        var available=tabs.stream().filter(b->b.active).toList();
        if(available.isEmpty())return true;
        int start=available.indexOf(selectedTab);
        if(start<0 && steps<0)start=0;
        var target=available.get(Math.floorMod(start+steps%available.size(),available.size()));
        if(target==selectedTab)return true;
        revealTab(tabs.indexOf(target));
        // Select the final page once, so a combined wheel event never opens intermediate server menus.
        target.onPress();
        return true;
    }
    private void revealTab(int index){
        int room=Math.max(3,(height-136)/20);
        if(index<tabScroll.offset())tabScroll.offset(index);
        else if(index>=tabScroll.offset()+room)tabScroll.offset(index-room+1);
        arrangeTabs();
    }
    @net.minecraftforge.eventbus.api.SubscribeEvent
    public static void scrollRail(net.minecraftforge.client.event.ScreenEvent.MouseScrolled.Pre e){
        var frame=ACTIVE.get(e.getScreen());
        if(frame!=null&&!GearOverlay.open(e.getScreen())&&frame.scroll(e.getMouseX(),e.getMouseY(),e.getScrollDelta()))e.setCanceled(true);
    }
    @net.minecraftforge.eventbus.api.SubscribeEvent
    public static void pressRail(net.minecraftforge.client.event.ScreenEvent.MouseButtonPressed.Pre e){
        var frame=ACTIVE.get(e.getScreen());
        if(frame!=null && e.getButton()==0 && !GearOverlay.open(e.getScreen()) && frame.tabScroll.press(e.getMouseX(),e.getMouseY())){
            frame.arrangeTabs();e.setCanceled(true);
        }
    }
    @net.minecraftforge.eventbus.api.SubscribeEvent
    public static void dragRail(net.minecraftforge.client.event.ScreenEvent.MouseDragged.Pre e){
        var frame=ACTIVE.get(e.getScreen());
        if(frame!=null && e.getMouseButton()==0 && frame.tabScroll.drag(e.getMouseX(),e.getMouseY())){
            frame.arrangeTabs();e.setCanceled(true);
        }
    }
    @net.minecraftforge.eventbus.api.SubscribeEvent
    public static void releaseRail(net.minecraftforge.client.event.ScreenEvent.MouseButtonReleased.Pre e){
        var frame=ACTIVE.get(e.getScreen());
        if(frame!=null && e.getButton()==0 && frame.tabScroll.release())e.setCanceled(true);
    }
    @net.minecraftforge.eventbus.api.SubscribeEvent
    public static void closeRail(net.minecraftforge.client.event.ScreenEvent.Closing e){ACTIVE.remove(e.getScreen());}
    @net.minecraftforge.eventbus.api.SubscribeEvent
    public static void opening(net.minecraftforge.client.event.ScreenEvent.Opening e){
        var old=ACTIVE.get(e.getCurrentScreen());
        if(old!=null && e.getNewScreen()!=null)SESSIONS.put(e.getNewScreen(),old.animation);
    }
    public void install(Consumer<AbstractWidget> add) {
        Screen owner=Minecraft.getInstance().screen;
        ACTIVE.put(owner,this);
        animation=SESSIONS.computeIfAbsent(owner,unused->new SessionMotion());
        arrangeTabs();
        var registered=RickTechnologyClientApi.toolbarActions();
        int count=toolCount();
        for (int i=0;i<registered.size();i++) {
            var action=registered.get(i);
            var button=new Button(left,top+2,20,20,action.label(),b->{
                var form=RickTechnologyClientApi.toolbarForm(action.id());
                if(form==null)navigation.accept(()->action.invoke().accept(hand));
                else GearOverlay.showAt(Minecraft.getInstance().screen,this,b.getX(),b.getY(),()->form.apply(hand));
            },supplier -> supplier.get()) {
                @Override protected void renderWidget(GuiGraphics g,int mx,int my,float dt){
                    g.renderOutline(getX(),getY(),20,20,isHoveredOrFocused()?GLOW:EDGE);
                    g.renderItem(action.icon().get(),getX()+2,getY()+2);
                }
            };
            button.setTooltip(Tooltip.create(action.label())); toolbar.add(button);add.accept(button);
        }
        if(toolbar.size()>count){
            var nextTools=GlassControls.button(left+width-18,top+3,15,18,Component.literal("›"),b->{toolsPage++;arrangeTools();});
            add.accept(nextTools);
        }
        arrangeTools();
    }
    private int toolCount(){return Math.min(6,Math.max(3,(bodyWidth-87)/22));}
    private int visibleTools(){return Math.min(toolCount(),toolbar.size()-toolsPage*toolCount());}
    private int toolX(int i){return left+width-(toolbar.size()>toolCount()?21:3)-(visibleTools()-i)*22;}
    private void arrangeTools(){
        int n=toolCount();toolsPage=Math.floorMod(toolsPage,Math.max(1,(toolbar.size()+n-1)/n));
        for(int i=0;i<toolbar.size();i++){
            Button button=toolbar.get(i);button.visible=i/n==toolsPage;
            if(button.visible)button.setX(toolX(i%n));
        }
    }
    public void draw(GuiGraphics g, Font font, Component title) {
        arrangeTabs();
        boolean glass=ConsoleAppearance.glass();
        if(!glass){
            moveContents(Minecraft.getInstance().screen,0);
            ClassicConsole.frame(g,font,this,title,toolX(0),visibleTools());
            dashboard.draw(g,font);
            tabScroll.draw(g);
            return;
        }
        long now=Util.getMillis();
        double index=Math.max(0,tabs.indexOf(selectedTab));
        var motion=animation.tabs;
        motion.aim(index,now);
        double position=motion.position(now);
        Screen screen=Minecraft.getInstance().screen;
        // Waypoints remain a child of the main panel. Their slide has its own target, independent of the selected rail tab.
        double bodyTarget=(screen instanceof PortalWaypointListScreen)?index+1:index;
        animation.body.aim(bodyTarget,now);
        int next=(int)Math.round(Math.max(-1,Math.min(1,bodyTarget-animation.body.position(now)))*10);
        if(!(screen instanceof PortalGunScreen || screen instanceof PortalWaypointListScreen))next=0;
        moveContents(screen,next);
        float entrance=(float)Math.pow(Math.max(0,1-(now-motion.opened)/195.0),3);
        GlassMaterial.body(g,left+2*entrance,top+5*entrance,width-4*entrance,height-5*entrance,17,accent);
        g.fill(left+8,top+24,left+width-8,top+25,0x35dfedff);
        g.fill(bodyX-3,top+30,bodyX-2,top+height-9,0x31dfedff);
        g.drawString(font,font.plainSubstrByWidth(title.getString(),Math.max(1,toolX(0)-left-16)),left+11,top+9,0xfff3faff,true);
        if(selectedTab!=null && selectedTab.visible){
            float y=selectedTab.getY()+(float)((position-index)*20);
            float elongation=(float)Math.min(2,Math.abs(position-motion.source)*Math.abs(position-index)*7);
            GlassMaterial.panel(g,selectedTab.getX(),y-elongation,selectedTab.getWidth(),18+2*elongation,8,accent,1);
        }
        dashboard.draw(g,font);
        tabScroll.draw(g);
    }
    private void moveContents(Screen screen,int next) {
        if(next==contentOffset || screen==null)return;
        for(var child:screen.children())if(child instanceof AbstractWidget widget && widget.getY()>=top+29 && widget.getX()>=bodyX-4)
            widget.setX(widget.getX()+next-contentOffset);
        contentOffset=next;
    }
    // Compact secondary surfaces share a rounded silhouette without another scene lookup.
    static void tint(GuiGraphics g,int x,int y,int w,int h,int color){
        if(h<7||w<8){g.fill(x,y,x+w,y+h,color);return;}
        g.fill(x+3,y,x+w-3,y+1,color);g.fill(x+1,y+1,x+w-1,y+3,color);
        g.fill(x,y+3,x+w,y+h-3,color);g.fill(x+1,y+h-3,x+w-1,y+h-1,color);
        g.fill(x+3,y+h-1,x+w-3,y+h,color);
    }
    int contentOffset(){return contentOffset;}
    public static Component mainTab(){return Component.translatable("gui.rick_technology.main_tab");}
    void beforeNavigation(Consumer<Runnable> callback){navigation=callback;}
    /** Keep row hit regions, drawing and widgets on the same responsive column grid. */
    record Columns(PortalConsole frame,int left,int width,int reference){
        int x(int column){return left+frame.contentOffset+span(column);}
        int span(int columns){return Math.round((float)columns*width/reference);}
    }
    Columns columns(int reference){return new Columns(this,bodyX,bodyWidth,reference);}
}
