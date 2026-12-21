package cn.zzydd.mcmod.rick_technology.client.screen;

import cn.zzydd.mcmod.rick_technology.client.api.RickTechnologyClientApi;
import cn.zzydd.mcmod.rick_technology.client.api.PanelScroll;
import cn.zzydd.mcmod.rick_technology.client.snapshot.SnapshotClient;
import cn.zzydd.mcmod.rick_technology.history.PortalHistoryEntry;
import cn.zzydd.mcmod.rick_technology.portal.PortalStyle;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import cn.zzydd.mcmod.rick_technology.network.HistoryBookmark;
import cn.zzydd.mcmod.rick_technology.network.ModNetworking;
import cn.zzydd.mcmod.rick_technology.network.WaypointMutationPayload;
import cn.zzydd.mcmod.rick_technology.network.WaypointListPayload;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

public final class PortalHistoryDetailScreen extends Screen {
    private PortalConsole frame;
    private PortalConsole.Columns columns;
    private static final int WIDTH = 300;
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
            .withZone(ZoneId.systemDefault());
    private final PortalHistoryScreen parent;
    private final PortalHistoryEntry entry;
    private Button backButton;
    private GlassControls.Action saveSource, saveDestination;
    private final PanelScroll scroll=new PanelScroll();
    private int viewTop, viewBottom;
    private boolean previewArmed;
    private int removing;
    private record Endpoint(List<FormattedCharSequence> lines,int height,int photoWidth,int kind) {}
    private record Hover(ResourceLocation texture,int x,int y,int width) {}

    public PortalHistoryDetailScreen(PortalHistoryScreen parent, PortalHistoryEntry entry) {
        super(Component.translatable("gui.rick_technology.history_detail_title"));
        this.parent = parent;
        this.entry = entry;
    }

    @Override
    protected void init() {
        frame=parent.gunScreen().childConsole(this,PortalConsole.mainTab(),this::addRenderableWidget);
        columns=frame.columns(WIDTH);
        int panelHeight = frame.height;
        int top = frame.top;
        previewArmed = false;
        saveSource = bookmark(false);
        saveDestination = bookmark(true);
        refreshBookmarks();
        backButton = addRenderableWidget(GlassControls.button(columns.x(105), top+panelHeight-23,columns.span(90),20,
                Component.translatable("gui.rick_technology.history_back"),button->minecraft.setScreen(parent)));
    }

    private GlassControls.Action bookmark(boolean destination) {
        var button = GlassControls.button(0,0,52,16,Component.empty(), ignored -> {
            var end = destination ? entry.destination() : entry.source();
            var list = parent.points();
            if (removing != 0) return;
            var point = list.bookmark(entry,destination);
            if (point == null) {
                minecraft.setScreen(new PortalWaypointEditScreen(list, parent.hand(), list.historyDraft(end),
                        this, entry.id(), destination));
                return;
            }
            var menu = parent.gunScreen().getMenu();
            removing = menu.bookmarks.nextSequence();
            var delete = new WaypointMutationPayload(WaypointMutationPayload.Action.DELETE,parent.hand(),point,
                    "",0,0,0,end.dimension(),false,0);
            ModNetworking.channel().sendToServer(new HistoryBookmark.Request(
                    menu.containerId,removing,entry.id(),destination,delete));
        });
        button.visible = false;
        return addRenderableWidget(button);
    }

    // 进详情时可能尚未收到首次列表。只更新当前菜单，不把同址旧点当成新点的身份。
    public void acceptWaypoints(WaypointListPayload payload) {
        if (payload.hand() != parent.hand()) return;
        parent.points().acceptWaypoints(payload.maximum(), payload.sortMode(), payload.descending(), payload.waypoints());
        refreshBookmarks();
    }

    private void refreshBookmarks() {
        label(saveSource,false);
        label(saveDestination,true);
    }

    public void bookmarkResult(HistoryBookmark.Reply reply) {
        if (reply.menu()==parent.gunScreen().getMenu().containerId && reply.sequence()==removing) removing = 0;
    }

    private void label(GlassControls.Action button,boolean destination) {
        boolean saved = parent.points().bookmark(entry,destination) != null;
        button.setMessage(Component.translatable("gui.rick_technology.history." + (saved ? "saved" : "save")));
        button.accent(frame.accent,saved);
    }

    // “详细”所在的位置可能正好落在新页面的缩略图上，不能一进来就遮住两端操作。
    @Override public void mouseMoved(double x, double y) {
        previewArmed = true;
        super.mouseMoved(x,y);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        PortalConsole.backdrop(graphics);
        int panelHeight = frame.height;
        int top = frame.top;
        if (backButton != null) backButton.setY(top + panelHeight - 23);
        frame.draw(graphics,font,title);

        historyPanel(graphics,columns.x(12),top+30,29);
        graphics.fill(columns.x(18), top + 37, columns.x(29), top + 55, styleColor(entry.style()));
        graphics.drawString(font, Component.translatable("gui.rick_technology.history_style",
                Component.translatable(styleKey(entry.style()))), columns.x(36), top + 35, 0xFFD5E4EA, false);
        graphics.drawString(font, Component.translatable("gui.rick_technology.history_created",
                TIME_FORMAT.format(Instant.ofEpochMilli(entry.createdAt()))),
                columns.x(36), top + 48, 0xFFB9CED7, false);

        viewTop=top+62;
        viewBottom=backButton.getY()-4;
        int available=viewBottom-viewTop;
        int photoWidth=Math.min(160,Math.min(columns.span(114), (available-26)*8/9));
        Endpoint source=drawEndpoint(entry.source(),1,photoWidth);
        Endpoint destination=drawEndpoint(entry.destination(),2,photoWidth);
        // Use pixel offsets because long dimensions, coordinates and BTC folder names wrap independently.
        scroll.layout(columns.x(300),viewTop,available,source.height+6+destination.height,available);
        int sourceY=viewTop-scroll.offset();
        Hover first,second;
        graphics.enableScissor(frame.bodyX,viewTop,frame.bodyX+frame.bodyWidth,viewBottom);
        try {
            first=paint(graphics,source,sourceY,mouseX,mouseY);
            second=paint(graphics,destination,sourceY+source.height+6,mouseX,mouseY);
        } finally {graphics.disableScissor();}
        scroll.draw(graphics);
        super.render(graphics, mouseX, mouseY, partialTick);
        frame.dashboard.tooltip(graphics,font,mouseX,mouseY);
        Hover hover=first!=null?first:second;
        if(hover!=null)WaypointPreview.enlarge(graphics,font,hover.texture,hover.x,hover.y,hover.width);
    }

    private Endpoint drawEndpoint(PortalHistoryEntry.Endpoint endpoint,int kind,int photoWidth) {
        int textWidth=columns.span(276)-photoWidth-18;
        List<FormattedCharSequence> lines=new ArrayList<>();
        lines.add(Component.translatable(kind==1?"gui.rick_technology.history_source_title":
                "gui.rick_technology.history_destination_title").getVisualOrderText());
        // UniverseHistoryDimensionMixin replaces only this display string, never the saved dimension.
        var display = RickTechnologyClientApi.displayDimension(endpoint.dimension());
        String dimension = display.toString();
        var name = display.getNamespace().equals("minecraft")
                ? Component.translatableWithFallback("dimension.rick_technology.minecraft." + display.getPath(),dimension)
                : Component.literal(dimension);
        lines.addAll(font.split(Component.translatable("gui.rick_technology.history_dimension",name),textWidth));
        lines.addAll(font.split(Component.translatable("gui.rick_technology.history_coordinates",
                endpoint.x(),endpoint.y(),endpoint.z()),textWidth));
        lines.addAll(font.split(Component.translatable("gui.rick_technology.history_direction",
                Component.translatable(endpoint.horizontal()?"gui.rick_technology.history_horizontal":
                        "gui.rick_technology.history_vertical")),textWidth));
        RickTechnologyClientApi.externalSaveDisplayInfo(endpoint.dimension()).ifPresent(info -> {
            lines.addAll(font.split(Component.translatable("gui.rick_technology.history_save_name",info.name()),textWidth));
            lines.addAll(font.split(Component.translatable("gui.rick_technology.history_save_folder",info.folder()),textWidth));
        });
        int height=Math.max(lines.size()*(font.lineHeight+1)+17,WaypointPreview.height(photoWidth)+10);
        return new Endpoint(lines,height,photoWidth,kind);
    }

    private Hover paint(GuiGraphics g,Endpoint panel,int y,int mx,int my){
        int x=columns.x(12), w=panel.photoWidth, h=WaypointPreview.height(w);
        historyPanel(g,x,y,panel.height);
        int px=x+columns.span(276)-6-w,py=y+(panel.height-h)/2;
        var button = panel.kind==1 ? saveSource : saveDestination;
        var heading = panel.lines.get(0);
        int space = px-6-(x+6+font.width(heading)+4);
        button.setWidth(Math.min(64, Math.max(38, space)));
        button.setPosition(px-6-button.getWidth(), y+3);
        // 按钮由 Screen 在裁剪区外统一绘制。滚出正文后也必须同时停止命中。
        button.visible = button.getY()>=viewTop && button.getY()+button.getHeight()<=viewBottom;
        button.active = button.visible && removing == 0 && !scroll.dragging();
        g.drawString(font,heading,x+6,y+7,0xffc8dbe1,ConsoleAppearance.glass());
        int line=y+22;
        for(int i=1;i<panel.lines.size();i++){
            g.drawString(font,panel.lines.get(i),x+6,line,0xffc8dbe1,ConsoleAppearance.glass());
            line+=font.lineHeight+1;
        }
        ResourceLocation texture=SnapshotClient.texture(entry.id(),panel.kind);
        boolean hot=previewArmed && texture!=null && !scroll.dragging() && my>=viewTop && my<viewBottom &&
                mx>=px && mx<px+w && my>=py && my<py+h;
        g.renderOutline(px-1,py-1,w+2,h+2,hot?0xffc1f3ff:0xff536972);
        if(texture==null){
            g.fill(px,py,px+w,py+h,0xa212222c);
            var labels=font.split(WaypointPreview.missing(entry.id(),panel.kind),w-6);
            int ty=py+(h-labels.size()*(font.lineHeight+1))/2;
            for(var label:labels){
                g.drawString(font,label,px+(w-font.width(label))/2,ty,0xffb8cdd9,false);
                ty+=font.lineHeight+1;
            }
        }else WaypointPreview.photo(g,font,texture,px,py,w,null);
        return hot?new Hover(texture,px,py,w):null;
    }

    @Override public boolean mouseScrolled(double x,double y,double delta){
        if(x<frame.bodyX || x>=frame.bodyX+frame.bodyWidth || y<viewTop || y>=viewBottom || delta==0)
            return super.mouseScrolled(x,y,delta);
        int before=scroll.offset();
        scroll.offset(before+(delta<0?18:-18));
        return before!=scroll.offset();
    }
    @Override public boolean mouseClicked(double x,double y,int button){
        if(button==0 && scroll.press(x,y))return true;
        return super.mouseClicked(x,y,button);
    }
    @Override public boolean mouseDragged(double x,double y,int button,double dx,double dy){
        if(button==0 && scroll.drag(x,y))return true;
        return super.mouseDragged(x,y,button,dx,dy);
    }
    @Override public boolean mouseReleased(double x,double y,int button){
        if(button==0 && scroll.release())return true;
        return super.mouseReleased(x,y,button);
    }

    private void historyPanel(GuiGraphics g,int x,int y,int height){
        if(ConsoleAppearance.glass())GlassControls.surface(g,x,y,columns.span(276),height,6,0x696c898f,0xaf26373d,0xb41b292f);
        else ClassicConsole.row(g,x,y,columns.span(276),height,false);
    }


    private String styleKey(PortalStyle style) {
        return switch (style) {
            case BLUE -> "gui.rick_technology.history_style_blue";
            case GREEN -> "gui.rick_technology.history_style_green";
            case YELLOW -> "gui.rick_technology.history_style_yellow";
        };
    }

    private int styleColor(PortalStyle style) {
        return switch (style) {
            case BLUE -> 0xFF2FAEFF;
            case GREEN -> 0xFF62F04B;
            case YELLOW -> 0xFFFFD339;
        };
    }

    @Override public void renderBackground(GuiGraphics graphics) { }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { minecraft.setScreen(parent); }
}
