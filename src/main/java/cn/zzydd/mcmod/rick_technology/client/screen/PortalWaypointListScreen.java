package cn.zzydd.mcmod.rick_technology.client.screen;

import cn.zzydd.mcmod.rick_technology.client.waypoint.WaypointColors;
import cn.zzydd.mcmod.rick_technology.history.PortalHistoryEntry;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import cn.zzydd.mcmod.rick_technology.network.WaypointListRequestPayload;
import cn.zzydd.mcmod.rick_technology.network.WaypointMutationPayload;
import cn.zzydd.mcmod.rick_technology.network.WaypointOrderPayload;
import cn.zzydd.mcmod.rick_technology.network.ModNetworking;
import cn.zzydd.mcmod.rick_technology.waypoint.PortalWaypoint;
import cn.zzydd.mcmod.rick_technology.waypoint.WaypointSortMode;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipPositioner;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import cn.zzydd.mcmod.rick_technology.client.api.PanelScroll;
import net.minecraft.world.InteractionHand;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import cn.zzydd.mcmod.rick_technology.waypoint.PortalWaypointStore;
import net.minecraft.Util;
import net.minecraft.util.FormattedCharSequence;
import java.util.List;
import java.util.Locale;

public final class PortalWaypointListScreen extends Screen {
    private PortalConsole frame;
    private PortalConsole.Columns columns;
    private static final int WIDTH = 360;
    public static final int VISIBLE_ROWS=6;
    private final GlassControls.Hover[] rowActions=GlassControls.hoverSlots(2*VISIBLE_ROWS);
    private final DeleteConfirmation<PortalWaypoint> deletes=new DeleteConfirmation<>();
    private final List<ConfirmDeleteButton<PortalWaypoint>> trash=new ArrayList<>();
    private int reservedNameWidth;
    private final Map<UUID, Slide> slides = new HashMap<>();
    private List<PortalWaypoint> displayed = List.of(), dragOrigin;
    private UUID dragging, fixedFirst;
    private double dragY, grabOffset;
    private long nextScroll;
    private UUID hovering;
    private long showAt;
    private int anchorX;
    private List<FormattedCharSequence> rowHint;
    private Screen pickerParent;
    private Component pickerHint;
    private Consumer<PortalWaypoint> pick;
    private Component noteReceipt;
    private long noteReceiptUntil;

    private record Slide(double from, int to, long start) {
        double at(long now) {
            double t = Math.min(1, Math.max(0, (now - start) / 155.0));
            double u = 1 - t;
            return to + (from - to) * u * u * (1 - 1.65 * t);
        }
    }

    public void fixedFirst(UUID id) { fixedFirst = id; }
    public boolean picking() { return pick != null; }

    void noteReceipt(Component message) {
        noteReceipt = message;
        noteReceiptUntil = Util.getMillis()+3600;
    }

    public static PortalWaypointListScreen picker(PortalGunScreen gun, Screen previous, Component purpose, Consumer<PortalWaypoint> choose) {
        var menu = gun.getMenu();
        var screen = new PortalWaypointListScreen(gun, menu.hand(), menu.tier(), false);
        screen.pickerParent = previous;
        screen.pickerHint = purpose;
        screen.pick = choose;
        return screen;
    }

    private int listTop() { return frame.top + 80; }
    public int rowY(int row) {
        int i = scroll + row;
        double position = i;
        if (i >= 0 && i < displayed.size()) {
            UUID id = displayed.get(i).id();
            if (id.equals(dragging)) return (int)Math.round(dragY - grabOffset);
            Slide slide = slides.get(id);
            if (slide != null) position = slide.at(Util.getMillis());
        }
        return listTop() + (int)Math.round((position-scroll) * ROW_HEIGHT) + scroller.bounce();
    }

    private void animate(List<PortalWaypoint> entries) {
        displayed = entries;
        long now = Util.getMillis();
        for (int i = scroll; i < Math.min(entries.size(),scroll+VISIBLE_ROWS); i++) {
            UUID id = entries.get(i).id();
            Slide old = slides.get(id);
            if (old == null || old.to != i)
                slides.put(id, new Slide(old == null ? i : Math.max(i-2,Math.min(i+2,old.at(now))), i, now));
        }
    }
    /** Reserve the last part of the name column for the optional per-row control. */
    public int reserveNameAction(int width){
        reservedNameWidth=width+3;
        return columns.x(186)-width-2;
    }
    private static final int ROW_HEIGHT = 22;
    private final PortalGunScreen parent;
    private final InteractionHand hand;
    private final PortalGunTier tier;
    private final boolean defaultHorizontal;
    private final List<PortalWaypoint> waypoints = new ArrayList<>();
    private EditBox search;
    private WaypointSortMode sortMode = WaypointSortMode.TIME;
    private boolean descending = true;
    private final PanelScroll scroller = new PanelScroll();
    private int scroll;
    private int maximum = 100;
    private GlassControls.Action customSortButton;
    private GlassControls.Action nameSortButton;
    private GlassControls.Action timeSortButton;

    public PortalWaypointListScreen(PortalGunScreen parent, InteractionHand hand,
                                    PortalGunTier tier, boolean defaultHorizontal) {
        super(Component.translatable("gui.rick_technology.waypoints"));
        this.parent = parent;
        this.hand = hand;
        this.tier = tier;
        this.defaultHorizontal = defaultHorizontal;
    }

    PortalGunScreen gunScreen(){return parent;}
    public InteractionHand hand() { return hand; }

    @Override
    protected void init() {
        hovering=null;
        frame=parent.childConsole(this,PortalConsole.mainTab(),this::addRenderableWidget);
        columns=frame.columns(WIDTH);
        int top = frame.top;
        reservedNameWidth=0; deletes.clear();trash.clear();
        for(int row=0;row<VISIBLE_ROWS;row++){
            var bin=new ConfirmDeleteButton<PortalWaypoint>(columns.x(329)-9,rowY(row),Component.translatable("gui.rick_technology.waypoint_delete_title"),deletes,
                    (entry,confirmed)->{
                        if(confirmed)ModNetworking.channel().sendToServer(new WaypointMutationPayload(
                                WaypointMutationPayload.Action.DELETE,hand,entry.id(),"",0,0,0,entry.dimension(),false,0));
                    });
            bin.visible=false;trash.add(addRenderableWidget(bin));
        }
        if (!picking()) {
            addRenderableWidget(GlassControls.button(columns.x(10), top + 30, columns.span(84), 20,
                    Component.translatable("gui.rick_technology.waypoint_create"), button -> createWaypoint()));
            addRenderableWidget(GlassControls.button(columns.x(100), top + 30, columns.span(84), 20,
                    Component.translatable("gui.rick_technology.portal_history"),
                    button -> minecraft.setScreen(new PortalHistoryScreen(this, parent, hand))));
        }
        search = GlassControls.field(font, columns.x(190), top + 30, columns.span(160), 20,
                Component.translatable("gui.rick_technology.waypoint_search"));
        search.setHint(Component.translatable("gui.rick_technology.waypoint_search"));
        search.setResponder(value -> {scroll=0;scroller.offset(0);deletes.clear();bindTrash(visibleEntries());});
        addRenderableWidget(search);
        customSortButton=addSort(WaypointSortMode.CUSTOM,10,110);
        nameSortButton=addSort(WaypointSortMode.NAME,124,110);
        timeSortButton=addSort(WaypointSortMode.TIME,238,112);
        ModNetworking.channel().sendToServer(new WaypointListRequestPayload(hand));
    }

    public void acceptWaypoints(int maximum, WaypointSortMode sortMode,
                                boolean descending, List<PortalWaypoint> entries) {
        this.maximum = maximum;
        // A reply to the sort click may arrive while the next drag is already in progress.
        if (dragging!=null && sortMode==this.sortMode && descending==this.descending && entries.equals(dragOrigin)) return;
        dragging = null; dragOrigin = null;
        this.sortMode = sortMode;
        this.descending = descending;
        waypoints.clear();
        waypoints.addAll(entries);
        updateSortButtons();
        clampScroll();
        bindTrash(visibleEntries());
    }

    private GlassControls.Action addSort(WaypointSortMode mode,int column,int span) {
        var button=addRenderableWidget(GlassControls.button(columns.x(column),frame.top+53,columns.span(span),20,
                sortText(mode), ignored->selectSort(mode)));
        button.accent(frame.accent, sortMode==mode);
        return button;
    }

    private Component sortText(WaypointSortMode mode) {
        String key = switch (mode) {
            case CUSTOM -> "gui.rick_technology.sort_custom";
            case NAME -> "gui.rick_technology.sort_name";
            case TIME -> "gui.rick_technology.sort_time";
        };
        String arrow = sortMode == mode && mode != WaypointSortMode.CUSTOM
                ? (descending ? "▼" : "▲") : "";
        return Component.translatable(key, arrow);
    }

    private void selectSort(WaypointSortMode mode) {
        if (sortMode == mode && mode != WaypointSortMode.CUSTOM) descending = !descending;
        else {
            sortMode = mode;
            descending = mode == WaypointSortMode.TIME;
        }
        updateSortButtons();
        scroll = 0;scroller.offset(0);deletes.clear();bindTrash(visibleEntries());
        ModNetworking.channel().sendToServer(new WaypointOrderPayload(WaypointOrderPayload.Action.SET_SORT,
                hand, WaypointMutationPayload.NEW_ID, sortMode, descending));
    }

    private void updateSortButtons() {
        if (customSortButton == null) return;
        customSortButton.setMessage(sortText(WaypointSortMode.CUSTOM));
        nameSortButton.setMessage(sortText(WaypointSortMode.NAME));
        timeSortButton.setMessage(sortText(WaypointSortMode.TIME));
        customSortButton.accent(frame.accent, sortMode == WaypointSortMode.CUSTOM);
        nameSortButton.accent(frame.accent, sortMode == WaypointSortMode.NAME);
        timeSortButton.accent(frame.accent, sortMode == WaypointSortMode.TIME);
    }

    private List<PortalWaypoint> visibleEntries() {
        String filter = search == null ? "" : search.getValue().trim().toLowerCase(Locale.ROOT);
        return sortMode.order(waypoints.stream().filter(e -> e.name().toLowerCase(Locale.ROOT).contains(filter)).toList(), descending);
    }

    private void createWaypoint() {
        if (minecraft == null || minecraft.player == null || waypoints.size() >= maximum) return;
        PortalWaypoint draft = new PortalWaypoint(WaypointMutationPayload.NEW_ID, defaultName(),
                minecraft.player.getBlockX(), minecraft.player.getBlockY(), minecraft.player.getBlockZ(),
                minecraft.player.level().dimension().location(), defaultHorizontal,
                WaypointColors.defaultFor(tier), System.currentTimeMillis());
        minecraft.setScreen(new PortalWaypointEditScreen(this, hand, draft, true));
    }

    PortalWaypoint historyDraft(PortalHistoryEntry.Endpoint end) {
        return new PortalWaypoint(WaypointMutationPayload.NEW_ID, defaultName(), end.x(), end.y(), end.z(),
                end.dimension(), end.horizontal(), WaypointColors.defaultFor(tier), System.currentTimeMillis());
    }

    UUID bookmark(PortalHistoryEntry entry, boolean destination) {
        var origin = new PortalWaypoint.Origin(entry.id(),destination);
        var end = destination ? entry.destination() : entry.source();
        for (var point : waypoints) {
            if (origin.equals(point.origin()) && point.matches(end)) return point.id();
        }
        return null;
    }

    String defaultName() {
        int number = 1;
        while (containsDefaultName(number)) number++;
        return Component.translatable("gui.rick_technology.waypoint_default_name", number).getString();
    }

    private boolean containsDefaultName(int number) {
        String candidate = Component.translatable("gui.rick_technology.waypoint_default_name", number).getString();
        return waypoints.stream().anyMatch(entry -> entry.name().equals(candidate));
    }

    private boolean canDrag(PortalWaypoint point) {
        return !picking() && sortMode == WaypointSortMode.CUSTOM && search.getValue().isBlank() && !point.id().equals(fixedFirst);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        hovering=null;
        if (button != 0) return super.mouseClicked(mouseX,mouseY,button);
        if(button==0 && scroller.press(mouseX,mouseY)){scrollChanged();return true;}
        if (super.mouseClicked(mouseX, mouseY, button)) return true;
        int top = frame.top;
        List<PortalWaypoint> entries = visibleEntries();
        for (int row = 0; row < VISIBLE_ROWS; row++) {
            int index = scroll + row;
            if (index >= entries.size()) break;
            int y = rowY(row);
            if (mouseY < y || mouseY >= y + 19) continue;
            PortalWaypoint entry = entries.get(index);
            if (mouseX >= columns.x(10) && mouseX < columns.x(224) && canDrag(entry)) {
                dragging = entry.id();
                dragOrigin = List.copyOf(waypoints);
                dragY = mouseY; grabOffset = mouseY-y;
                nextScroll = Util.getMillis()+160;
                deletes.clear();
                return true;
            }
            if (mouseX >= columns.x(226) && mouseX < columns.x(266)) {
                playButtonSound();
                if (picking()) { pick.accept(entry); minecraft.setScreen(pickerParent); }
                else { parent.applyWaypoint(entry); minecraft.setScreen(parent); }
                return true;
            }
            if (!picking() && mouseX >= columns.x(268) && mouseX < columns.x(306)) {
                playButtonSound();
                minecraft.setScreen(new PortalWaypointEditScreen(this, hand, entry, false));
                return true;
            }

        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if(mouseX<frame.bodyX || mouseX>=frame.bodyX+frame.bodyWidth || mouseY<frame.top+80 ||
                mouseY>=frame.top+80+ROW_HEIGHT*VISIBLE_ROWS || !scroller.wheel(delta)) return false;
        scrollChanged();
        return true;
    }

    private void scrollChanged(){
        hovering=null;
        deletes.clear();
        scroll=scroller.offset();
        bindTrash(visibleEntries());
    }

    @Override public boolean mouseDragged(double x,double y,int button,double dx,double dy){
        if (button==0 && dragging!=null) { dragTo(x,y); return true; }
        if(button==0 && scroller.drag(x,y)){scrollChanged();return true;}
        return super.mouseDragged(x,y,button,dx,dy);
    }
    @Override public boolean mouseReleased(double x,double y,int button){
        if (button==0 && dragging!=null) { finishDrag(overList(x,y)); return true; }
        if(button==0 && scroller.release())return true;
        return super.mouseReleased(x,y,button);
    }

    private boolean overList(double x, double y) {
        return x >= columns.x(10) && x <= columns.x(350) && y >= listTop() && y < listTop()+VISIBLE_ROWS*ROW_HEIGHT;
    }
    private void dragTo(double x,double y) {
        dragY = Math.max(listTop()+grabOffset,Math.min(listTop()+VISIBLE_ROWS*ROW_HEIGHT-19+grabOffset,y));
        if (!overList(x,y)) return;
        List<PortalWaypoint> entries = visibleEntries();
        long now=Util.getMillis();
        int edge=y<listTop()+12 ? -1 : y>listTop()+VISIBLE_ROWS*ROW_HEIGHT-12 ? 1 : 0;
        if (edge!=0 && now>=nextScroll) {
            scroller.offset(Math.max(0,Math.min(Math.max(0,entries.size()-VISIBLE_ROWS),scroll+edge)));
            scroll=scroller.offset(); nextScroll=now+125;
        }
        int floor=!entries.isEmpty() && entries.get(0).id().equals(fixedFirst) ? 1 : 0;
        int slot=Math.min(entries.size(),Math.max(floor,scroll+(int)Math.floor((y-listTop()+ROW_HEIGHT/2.0)/ROW_HEIGHT)));
        UUID before=slot<entries.size()?entries.get(slot).id():null;
        PortalWaypointStore.place(waypoints,dragging,before);
        animate(visibleEntries());
    }

    private void finishDrag(boolean commit) {
        UUID id=dragging;
        if (id==null) return;
        double from=scroll+(dragY-grabOffset-listTop())/ROW_HEIGHT;
        dragging=null;
        if (!commit) { waypoints.clear();waypoints.addAll(dragOrigin); }
        else if (!waypoints.equals(dragOrigin)) {
            int i=0;
            while(i<waypoints.size() && !waypoints.get(i).id().equals(id)) i++;
            UUID before=i+1<waypoints.size()?waypoints.get(i+1).id():null;
            ModNetworking.channel().sendToServer(new WaypointOrderPayload(WaypointOrderPayload.Action.PLACE,hand,id,sortMode,descending,before));
        }
        dragOrigin=null;
        List<PortalWaypoint> entries=visibleEntries();
        for (int i=0;i<entries.size();i++) if(entries.get(i).id().equals(id)) {
            slides.put(id,new Slide(from,i,Util.getMillis()));break;
        }
        animate(entries);
    }

    @Override public boolean keyPressed(int key,int scan,int modifiers) {
        if (key==256 && dragging!=null) { finishDrag(false);return true; }
        return super.keyPressed(key,scan,modifiers);
    }

    private void bindTrash(List<PortalWaypoint> entries){
        scroller.layout(columns.x(358),frame.top+80,VISIBLE_ROWS*ROW_HEIGHT,entries.size(),VISIBLE_ROWS);
        scroll=scroller.offset();
        for(int row=0;row<trash.size();row++){
            var bin=trash.get(row);int index=scroll+row;
            PortalWaypoint point=index<entries.size()?entries.get(index):null;
            bin.setY(rowY(row));bin.bind(point,0);bin.visible=!picking() && point!=null && dragging==null;
        }
    }
    private void clampScroll() {
        scroller.layout(columns.x(358),frame.top+80,VISIBLE_ROWS*ROW_HEIGHT,visibleEntries().size(),VISIBLE_ROWS);
        scroll=scroller.offset();
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        PortalConsole.backdrop(graphics);
        int top = frame.top;
        frame.draw(graphics,font,title);
        if(picking())graphics.drawString(font,font.plainSubstrByWidth(pickerHint.getString(),columns.span(172)),
                columns.x(12),top+36,0xFFB8CED4,false);
        List<PortalWaypoint> entries = visibleEntries();
        if (dragging!=null) { dragTo(mouseX,mouseY); entries=visibleEntries(); }
        animate(entries);
        bindTrash(entries);
        graphics.enableScissor(columns.x(9),listTop()-2,columns.x(351),listTop()+VISIBLE_ROWS*ROW_HEIGHT+2);
        int heldRow=-1,hotY=0;
        PortalWaypoint hot=null;
        for (int row=0;row<VISIBLE_ROWS && scroll+row<entries.size();row++) {
            var entry=entries.get(scroll+row);
            if(entry.id().equals(dragging)) heldRow=row;
            else {
                int y=rowY(row);
                drawRow(graphics,entry,row,y,false,mouseX,mouseY);
                if (mouseY>=y && mouseY<y+19 && mouseX>=columns.x(10) && mouseX<columns.x(350)) {
                    hot=entry;
                    hotY=y;
                }
            }
        }
        if(heldRow>=0) drawRow(graphics,entries.get(scroll+heldRow),heldRow,rowY(heldRow),true,mouseX,mouseY);
        graphics.disableScissor();
        if (noteReceipt != null && Util.getMillis() < noteReceiptUntil) {
            var lines = font.split(noteReceipt,columns.span(334));
            int y = top + (lines.size() == 1 ? 217 : 212);
            for (var line : lines) {
                graphics.drawString(font,line,columns.x(10),y,0xffa4f5b6,true);
                if ((y += font.lineHeight+1) > top+224) break;
            }
        } else graphics.drawString(font, Component.translatable("gui.rick_technology.waypoint_count",
                waypoints.size(), maximum), columns.x(10), top + 217, 0xFFB9CED7, false);
        scroller.draw(graphics);
        boolean preview=showPreview(hot, mouseX);
        rowHint=preview?List.of():null;
        try {
            super.render(graphics, mouseX, mouseY, partialTick);
            if(preview)WaypointPreview.row(graphics,font,hot,anchorX,hotY,rowHint);
        } finally { rowHint=null; }
        frame.dashboard.tooltip(graphics,font,mouseX,mouseY);
    }

    private boolean showPreview(PortalWaypoint hot,int mouseX){
        if(hot==null || dragging!=null || scroller.dragging()){
            hovering=null;
            return false;
        }
        long now=Util.getMillis();
        if(!hot.id().equals(hovering)){
            hovering=hot.id();
            showAt=now+200;
            anchorX=mouseX;
        }
        if(now<showAt){anchorX=mouseX;return false;}
        return true;
    }

    // The addon star and the two-stage delete button own their translated hints. Fold those exact
    // lines into the active row card only while rendering it. Keyboard-only tooltips stay native.
    @Override public void setTooltipForNextRenderPass(Tooltip tooltip,ClientTooltipPositioner position,boolean focused){
        if(rowHint!=null && !minecraft.getLastInputType().isKeyboard())rowHint=tooltip.toCharSequence(minecraft);
        else super.setTooltipForNextRenderPass(tooltip,position,focused);
    }

    private void drawRow(GuiGraphics graphics,PortalWaypoint entry,int row,int y,boolean held,int mx,int my) {
        int left=columns.x(10), width=columns.x(350)-left;
        boolean hot=mx>=left && mx<left+width && my>=y && my<y+19;
        boolean glass=ConsoleAppearance.glass();
        if(!glass)ClassicConsole.row(graphics,left,y,width,19,held);
        else if(held) GlassMaterial.panel(graphics,left,y,width,19,6,frame.accent,.8f);
        else GlassControls.surface(graphics,left,y,width,19,5,hot?0x947f9ba3:0x535a737c,
                hot?0xc0354954:0xae203139,hot?0xc0233741:0xad17272f);
        int dye=WaypointColors.argb(entry.color());
        if(glass)GlassControls.surface(graphics,columns.x(15),y+5,columns.x(24)-columns.x(15),9,3,0x99e6f3ee,dye,dye);
        else graphics.fill(columns.x(15),y+5,columns.x(24),y+14,dye);
        // Full-bright dyes are useful as swatches; lighten the lettering over the translucent row.
        int ink=WaypointColors.labelColor(entry.color());
        if(glass)ink=net.minecraft.util.FastColor.ARGB32.lerp(.43f,ink,0xfff1f8f9);
        graphics.drawString(font,font.plainSubstrByWidth(entry.name(),columns.x(186)-columns.x(29)-4-reservedNameWidth),
                columns.x(29),y+6,ink,false);
        if(canDrag(entry)) for(int dy=6;dy<=12;dy+=3)
            graphics.fill(columns.x(203),y+dy,columns.x(215),y+dy+1,0xFF91ABB2);
        drawMiniButton(graphics,columns.x(226),y,columns.span(40),Component.translatable("gui.rick_technology.select"),mx,my,rowActions[2*row]);
        if(!picking())drawMiniButton(graphics,columns.x(268),y,columns.span(38),Component.translatable("gui.rick_technology.edit"),mx,my,rowActions[2*row+1]);
    }

    private void drawMiniButton(GuiGraphics graphics, int x, int y, int width, Component text, int mx, int my, GlassControls.Hover motion) {
        if(!ConsoleAppearance.glass()){ClassicConsole.miniButton(graphics,font,x,y,width,19,text);return;}
        boolean hover=mx>=x && mx<x+width && my>=y && my<y+19;
        motion.draw(graphics,x,y+2,width,15,hover,true,frame.accent);
        graphics.drawString(font,text,x+(width-font.width(text))/2,y+6,0xffecf5f7,false);
    }

    private void playButtonSound() {
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
    }

    @Override
    public void renderBackground(GuiGraphics graphics) {
        // The panel draws its own clear dim layer before Screen.render() is called.
        // Keeping this empty prevents Screen.render() from applying the vanilla blur a second time.
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override public void onClose() { minecraft.setScreen(picking()?pickerParent:parent); }
}
