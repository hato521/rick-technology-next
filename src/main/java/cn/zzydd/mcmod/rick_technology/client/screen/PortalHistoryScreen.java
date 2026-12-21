package cn.zzydd.mcmod.rick_technology.client.screen;

import cn.zzydd.mcmod.rick_technology.history.PortalHistoryEntry;
import cn.zzydd.mcmod.rick_technology.history.PortalHistoryStore;
import cn.zzydd.mcmod.rick_technology.network.PortalHistoryListRequestPayload;
import cn.zzydd.mcmod.rick_technology.network.PortalHistoryMutationPayload;
import cn.zzydd.mcmod.rick_technology.network.ModNetworking;
import cn.zzydd.mcmod.rick_technology.portal.PortalStyle;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import cn.zzydd.mcmod.rick_technology.client.api.PanelScroll;
import net.minecraft.world.InteractionHand;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

public final class PortalHistoryScreen extends Screen {
    private PortalConsole frame;
    private PortalConsole.Columns columns;
    private static final int WIDTH = 380;
    private static final int ROW_HEIGHT = 31;
    private static final int VISIBLE_ROWS = 5;
    private final GlassControls.Hover[] rowActions=GlassControls.hoverSlots(3*VISIBLE_ROWS);
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
            .withZone(ZoneId.systemDefault());
    private final PortalWaypointListScreen parent;
    private final PortalGunScreen gunScreen;
    private final InteractionHand hand;
    private final List<PortalHistoryEntry> entries = new ArrayList<>();
    private final DeleteConfirmation<java.util.UUID> deletes=new DeleteConfirmation<>();
    private final List<ConfirmDeleteButton<java.util.UUID>> trash=new ArrayList<>();
    private ConfirmDeleteButton<java.util.UUID> clearAll;
    private final PanelScroll scroller = new PanelScroll();
    private int scroll;
    private int windowStart;
    private int totalEntries;
    private boolean requestInFlight;

    public PortalHistoryScreen(PortalWaypointListScreen parent, PortalGunScreen gunScreen, InteractionHand hand) {
        super(Component.translatable("gui.rick_technology.portal_history_title"));
        this.parent = parent;
        this.gunScreen = gunScreen;
        this.hand = hand;
    }

    PortalGunScreen gunScreen(){return gunScreen;}
    public PortalWaypointListScreen points(){return parent;}
    public InteractionHand hand() { return hand; }

    @Override
    protected void init() {
        frame=gunScreen.childConsole(this,PortalConsole.mainTab(),this::addRenderableWidget);
        columns=frame.columns(WIDTH);
        int top = frame.top;
        deletes.clear();trash.clear();
        clearAll=addRenderableWidget(new ConfirmDeleteButton<>(columns.x(370)-18,top+28,
                Component.translatable("gui.rick_technology.history_clear_title"),deletes,(id,confirmed)->{
                    if(confirmed)ModNetworking.channel().sendToServer(new PortalHistoryMutationPayload(PortalHistoryMutationPayload.Action.CLEAR,hand,id));
                }));
        for(int row=0;row<VISIBLE_ROWS;row++){
            var bin=new ConfirmDeleteButton<java.util.UUID>(columns.x(338)-9,top+58+row*ROW_HEIGHT,
                    Component.translatable("gui.rick_technology.history_delete_title"),deletes,(id,confirmed)->{
                        if(confirmed)ModNetworking.channel().sendToServer(new PortalHistoryMutationPayload(PortalHistoryMutationPayload.Action.DELETE,hand,id));
                    });
            trash.add(addRenderableWidget(bin));
        }
        bindTrash();
        requestPage(0);
    }

    public void acceptPage(int offset, int total, List<PortalHistoryEntry> received) {
        requestInFlight = false;
        totalEntries = Math.max(0, total);
        deletes.clear();
        windowStart=offset;
        entries.clear();
        entries.addAll(received);
        clampScroll();bindTrash();
        requestNextPageIfNeeded();
    }

    private void requestPage(int offset) {
        if (requestInFlight) return;
        requestInFlight = true;
        ModNetworking.channel().sendToServer(new PortalHistoryListRequestPayload(hand, Math.max(0, offset)));
    }

    private void requestNextPageIfNeeded() {
        // Hold only the server window around the visible rows, even after a long thumb drag.
        int end=Math.min(totalEntries,scroll+VISIBLE_ROWS);
        if(!requestInFlight && (scroll<windowStart || end>windowStart+entries.size())) {
            int margin=(cn.zzydd.mcmod.rick_technology.network.PortalHistoryListPayload.PAGE_SIZE-VISIBLE_ROWS)/2;
            requestPage(Math.max(0,scroll-margin));
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if(button==0 && scroller.press(mouseX,mouseY)){scrollChanged();return true;}
        if (super.mouseClicked(mouseX, mouseY, button)) return true;
        int top = frame.top;
        for (int row = 0; row < VISIBLE_ROWS; row++) {
            int index = scroll + row - windowStart;
            if(index<0)continue;
            if (index >= entries.size()) break;
            int y = top + 52 + row * ROW_HEIGHT + scroller.bounce();
            if (mouseY < y || mouseY >= y + 30) continue;
            PortalHistoryEntry entry = entries.get(index);
            if (mouseX >= columns.x(208) && mouseX < columns.x(248)) {
                playButtonSound();
                minecraft.setScreen(new PortalHistoryDetailScreen(this, entry));
                return true;
            }
            if (mouseX >= columns.x(250) && mouseX < columns.x(284)) {
                playButtonSound();
                gunScreen.applyHistoryEndpoint(entry.source());
                minecraft.setScreen(gunScreen);
                return true;
            }
            if (mouseX >= columns.x(286) && mouseX < columns.x(320)) {
                playButtonSound();
                gunScreen.applyHistoryEndpoint(entry.destination());
                minecraft.setScreen(gunScreen);
                return true;
            }

        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if(mouseX<frame.bodyX || mouseX>=frame.bodyX+frame.bodyWidth || mouseY<frame.top+52 ||
                mouseY>=frame.top+52+ROW_HEIGHT*VISIBLE_ROWS || !scroller.wheel(delta)) return false;
        scrollChanged();
        return true;
    }

    private void scrollChanged(){
        deletes.clear();
        scroll=scroller.offset();
        bindTrash();requestNextPageIfNeeded();
    }

    @Override public boolean mouseDragged(double x,double y,int button,double dx,double dy){
        if(button==0 && scroller.drag(x,y)){scrollChanged();return true;}
        return super.mouseDragged(x,y,button,dx,dy);
    }
    @Override public boolean mouseReleased(double x,double y,int button){
        if(button==0 && scroller.release())return true;
        return super.mouseReleased(x,y,button);
    }

    private void bindTrash(){
        if(clearAll==null)return;
        clearAll.bind(entries.isEmpty()?null:PortalHistoryMutationPayload.NO_ID,totalEntries);
        for(int row=0;row<trash.size();row++){
            var bin=trash.get(row);int index=scroll+row-windowStart;
            bin.setY(frame.top+58+row*ROW_HEIGHT+scroller.bounce());
            bin.visible=index>=0 && index<entries.size();
            bin.bind(bin.visible?entries.get(index).id():null,0);
        }
    }
    private void clampScroll() {
        scroller.layout(columns.x(378),frame.top+52,VISIBLE_ROWS*ROW_HEIGHT,totalEntries,VISIBLE_ROWS);
        scroll=scroller.offset();
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        PortalConsole.backdrop(graphics);
        int top = frame.top;
        frame.draw(graphics,font,title);
        bindTrash();
        for (int row = 0; row < VISIBLE_ROWS; row++) {
            int index = scroll + row - windowStart;
            if(index<0)continue;
            if (index >= entries.size()) break;
            PortalHistoryEntry entry = entries.get(index);
            int y = top + 52 + row * ROW_HEIGHT + scroller.bounce();
            int style=styleColor(entry.style());
            if(ConsoleAppearance.glass()){
                GlassControls.surface(graphics,columns.x(10),y,columns.x(370)-columns.x(10),30,5,
                        0x696c898f,0xaf26373d,0xb41b292f);
                GlassControls.surface(graphics,columns.x(15),y+5,columns.x(23)-columns.x(15),20,3,0x85dae8e6,style,style);
            }else{
                ClassicConsole.row(graphics,columns.x(10),y,columns.x(370)-columns.x(10),30,false);
                graphics.fill(columns.x(15),y+5,columns.x(23),y+25,style);
            }
            graphics.drawString(font, font.plainSubstrByWidth(TIME_FORMAT.format(Instant.ofEpochMilli(entry.createdAt())),columns.span(175)),
                    columns.x(29), y + 11, 0xFFD5E4EA, false);
            drawMiniButton(graphics, columns.x(208), y + 5, columns.span(40),
                    Component.translatable("gui.rick_technology.history_detail"),rowActions[3*row],mouseX,mouseY);
            drawMiniButton(graphics, columns.x(250), y + 5, columns.span(34),
                    Component.translatable("gui.rick_technology.history_source"),rowActions[3*row+1],mouseX,mouseY);
            drawMiniButton(graphics, columns.x(286), y + 5, columns.span(34),
                    Component.translatable("gui.rick_technology.history_destination"),rowActions[3*row+2],mouseX,mouseY);
        }
        graphics.drawString(font, Component.translatable("gui.rick_technology.history_count",
                totalEntries, PortalHistoryStore.maximum()), columns.x(10), top + 218, 0xFFB9CED7, false);
        scroller.draw(graphics);
        super.render(graphics, mouseX, mouseY, partialTick);
        frame.dashboard.tooltip(graphics,font,mouseX,mouseY);
    }

    private int styleColor(PortalStyle style) {
        return switch (style) {
            case BLUE -> 0xFF2FAEFF;
            case GREEN -> 0xFF62F04B;
            case YELLOW -> 0xFFFFD339;
        };
    }

    private void drawMiniButton(GuiGraphics graphics,int x,int y,int width,Component text,GlassControls.Hover motion,int mx,int my) {
        if(!ConsoleAppearance.glass()){ClassicConsole.miniButton(graphics,font,x,y,width,20,text);return;}
        boolean hot=mx>=x && mx<x+width && my>=y-5 && my<y+25;
        motion.draw(graphics,x,y,width,20,hot,true,frame.accent);
        graphics.drawString(font,text,x+(width-font.width(text))/2,y+6,0xffecf5f7,false);
    }

    private void playButtonSound() {
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
    }

    @Override public void renderBackground(GuiGraphics graphics) { }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { minecraft.setScreen(parent); }
}
