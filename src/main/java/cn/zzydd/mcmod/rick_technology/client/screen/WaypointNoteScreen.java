package cn.zzydd.mcmod.rick_technology.client.screen;

import cn.zzydd.mcmod.rick_technology.client.waypoint.WaypointColors;
import cn.zzydd.mcmod.rick_technology.item.WaypointNoteItem;
import cn.zzydd.mcmod.rick_technology.item.WaypointNoteItem.Note;
import cn.zzydd.mcmod.rick_technology.menu.PortalGunMenu;
import cn.zzydd.mcmod.rick_technology.network.ModNetworking;
import cn.zzydd.mcmod.rick_technology.network.NotePackets.*;
import cn.zzydd.mcmod.rick_technology.waypoint.PortalWaypoint;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import cn.zzydd.mcmod.rick_technology.client.snapshot.SnapshotClient;
import cn.zzydd.mcmod.rick_technology.snapshot.SnapshotImage;
import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;

import static cn.zzydd.mcmod.rick_technology.item.WaypointNoteItem.text;

/** The paper always shows the actual message. Editing a recipient's copy never changes the paper. */
public final class WaypointNoteScreen extends Screen {
    private static final int W = 302, H = 220, MINT = 0xff94ebc4, INK = 0xff243337;
    private final Preview preview;
    private final Note note;
    private final PortalWaypointEditScreen editor;
    private LostAddress lost;
    private DynamicTexture photo;
    private ResourceLocation image;
    private boolean requested;
    private int left, top, color;
    private boolean saving, pending, error;
    private String draft;
    private EditBox field;
    private Component status;

    private WaypointNoteScreen(Preview preview, Note note, PortalWaypointEditScreen editor) {
        super(text(preview.writing() ? "write" : "read"));
        this.preview = preview;
        this.note = note;
        this.editor = editor;
        if (preview.missing() != null) unavailable(preview.missing());
        color = note.color();
        draft = preview.suggestion();
    }

    public static void open(Preview m) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || !(mc.player.containerMenu instanceof PortalGunMenu menu)
                || m.menu() != menu.containerId) return;
        PortalWaypointEditScreen editor = null;
        if (m.writing()) {
            if (!(mc.screen instanceof PortalWaypointEditScreen page) || !page.takePreview(m.editor(),null)) return;
            editor = page;
        } else if (!(mc.screen instanceof PortalGunScreen)) return;
        Note note = WaypointNoteItem.read(m.paper());
        if (note != null) mc.setScreen(new WaypointNoteScreen(m,note,editor));
    }

    public static void reply(Reply result) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || !(mc.player.containerMenu instanceof PortalGunMenu menu)
                || menu.containerId != result.menu()) return;
        if (mc.screen instanceof PortalWaypointEditScreen edit && edit.takePreview(result.key(),result.message())) return;
        if (!(mc.screen instanceof WaypointNoteScreen page) || !result.key().equals(page.preview.ticket())) return;
        if (result.done()) {
            if (page.editor != null) page.editor.printed(result.message());
            else {
                mc.player.displayClientMessage(result.message(),true);
                page.leave();
            }
        } else if (result.missing()) {
            page.unavailable(result.message());
            page.rebuildWidgets();
        } else if (page.lost != null) {
            // 删除通知先于已经在路上的拒绝回执。不能再把失效页改回可操作状态。
            return;
        } else {
            page.pending = false;
            page.error = true;
            page.status = result.message();
            if (!result.suggestion().isEmpty()) page.draft = result.suggestion();
            page.rebuildWidgets();
        }
    }

    private void unavailable(Component reason) {
        lost = new LostAddress();
        saving = pending = false;
        status = reason;
        error = true;
    }

    private Component hint() {
        if (preview.writing()) return text("cost");
        if (!saving) return text(preview.existing() ? "known" : "keep");
        if (preview.existing()) return text("known");
        return text(preview.suggestion().equals(note.name()) ? "own" : "renamed");
    }

    @Override protected void init() {
        ConsoleViewport.fit(this);
        left = (width-W)/2;
        top = (height-H)/2;
        if (!requested) {
            requested = true;
            var bytes = WaypointNoteItem.photo(preview.paper());
            if (bytes.length != 0) SnapshotClient.notePhoto(bytes,pixels -> {
                if (minecraft.screen != this) { pixels.close(); return; }
                photo = new DynamicTexture(pixels);
                image = RickPortalTechnology.id("note/"+preview.ticket());
                minecraft.getTextureManager().register(image,photo);
            });
        }
        if (status == null) status = hint();
        if (lost != null) {
            field = null;
            button(14,187,W-28,text("close"),this::leave);
        } else if (preview.writing() || saving) {
            int w = saving ? 206 : W-28;
            field = GlassControls.field(font,left+14,top+137,w,18,text(saving ? "name" : "message"));
            field.setMaxLength(PortalWaypoint.MAX_NAME_LENGTH);
            field.setValue(draft);
            field.setCursorPosition(0);
            // 长名称冲突时让人直接看见新增的序号。
            if (saving && !preview.suggestion().equals(note.name())) field.moveCursorToEnd();
            field.setHighlightPos(field.getCursorPosition());
            field.setResponder(value -> {
                draft = value;
                status = saving ? text("own") : text("cost");
                error = false;
            });
            field.setEditable(!pending);
            addRenderableWidget(field);
            if (saving) {
                var dye = addRenderableWidget(GlassControls.button(left+232,top+137,56,18,colorLabel(),btn -> {
                    color = (color+1)%PortalWaypoint.COLOR_COUNT;
                    btn.setMessage(colorLabel());
                }));
                dye.setTooltip(net.minecraft.client.gui.components.Tooltip.create(text("color")));
                dye.active = !pending;
            }
            button(14,187,135,preview.writing() ? text("print") : text("confirm"),
                    () -> send(saving ? Action.SAVE : Action.PRINT));
            button(153,187,135,Component.translatable("gui.rick_technology.cancel"),this::onClose);
        } else {
            field = null;
            button(14,187,90,text("select"),() -> send(Action.SELECT));
            button(108,187,90,text("save"),() -> {
                saving = true;
                status = null;
                error = false;
                rebuildWidgets();
            });
            button(202,187,86,Component.translatable("gui.rick_technology.cancel"),this::onClose);
        }
    }

    private Component colorLabel() { return text("dye",color + 1); }

    private GlassControls.Action button(int x,int y,int w,Component label,Runnable action) {
        var b = addRenderableWidget(GlassControls.button(left+x,top+y,w,19,label,btn -> {
            if (!pending) action.run();
        }));
        // 读条页的「设为目标」没有选中状态。印制、确认收藏和关闭保留原来的强调。
        b.accent(MINT,x == 14 && (preview.writing() || saving || lost != null));
        b.active = !pending;
        return b;
    }

    private void send(Action action) {
        if (pending || lost != null) return;
        if (action == Action.SAVE && !WaypointNoteItem.validName(draft.trim())) {
            status = text("invalid_name"); error = true; return;
        }
        pending = true;
        error = false;
        status = text("pending");
        rebuildWidgets();
        ModNetworking.channel().sendToServer(new Request(preview.menu(),preview.ticket(),action,draft,color));
    }

    private void leave() {
        if (editor != null) minecraft.setScreen(editor);
        else if (minecraft.player != null && minecraft.player.containerMenu.containerId == preview.menu())
            minecraft.player.closeContainer();
        else minecraft.setScreen(null);
    }

    @Override public void removed() {
        if (photo != null) {
            minecraft.getTextureManager().release(image);
            photo.close();
            photo = null;
            image = null;
        }
    }

    @Override public void onClose() {
        if (pending) { leave(); return; }
        if (!saving) { leave(); return; }
        saving = false;
        status = null;
        error = false;
        rebuildWidgets();
    }

    @Override public void tick() {
        if (field != null) field.tick();
        if (minecraft.player == null || !(minecraft.player.containerMenu instanceof PortalGunMenu menu)
                || menu.containerId != preview.menu()) minecraft.setScreen(null);
    }

    @Override public void render(GuiGraphics g,int mx,int my,float dt) {
        int x = left, y = top;
        if (!GlassControls.standalone(g,x,y,W,H,MINT)) ClassicConsole.dialog(g,width,height,x,y,W,H);
        g.renderItem(preview.paper(),x+13,y+6);
        g.drawString(font,saving ? text("save") : title,x+34,y+10,0xffeff8fa,true);
        String author = font.plainSubstrByWidth(text("from",note.author()).getString(),162);
        g.drawString(font,author,x+W-15-font.width(author),y+10,0xffc1d7de,true);
        paper(g,x+14,y+28,W-28,field == null ? 111 : 84);
        if (field != null) {
            g.drawString(font,text(saving ? "name" : "message"),x+15,y+121,0xffd7e7e8,true);
            String count = draft.length() + " / " + PortalWaypoint.MAX_NAME_LENGTH;
            g.drawString(font,count,x+W-15-font.width(count),y+121,0xffd7e7e8,true);
            if (saving) g.fill(x+223,y+140,x+230,y+153,WaypointColors.argb(color));
        }
        int yy = y + (field != null ? 162 : 152);
        for (var line : font.split(status,W-28)) {
            g.drawString(font,line,x+14,yy,error ? 0xffffada3 : 0xffd9eceb,true);
            yy += font.lineHeight+1;
            if (yy > y+178) break;
        }
        super.render(g,mx,my,dt);
    }

    private void paper(GuiGraphics g,int x,int y,int w,int h) {
        int dye = WaypointColors.argb(note.color());
        g.fill(x+2,y+3,x+w+2,y+h+3,0x50201409);
        g.fillGradient(x,y,x+w,y+h,0xfffff9de,0xfff4e8be);
        g.fill(x,y,x+5,y+h,dye);
        g.fill(x+9,y,x+10,y+h,0x3fb76860);
        // A folded corner and matching colored strip repeat the inventory icon.
        for (int i=0;i<9;i++) g.fill(x+w-9+i,y+i,x+w,y+i+1,0xffd9c596);
        String line = preview.writing() && !draft.isBlank() ? draft.trim() : note.name();
        int imgX = x+w-109, imgY = y+(h-20-54)/2;
        // 纸条自带这一张冻结的小图。旧纸、缺图、损坏图片均留空，绝不向原作者重新查图。
        g.fill(imgX-2,imgY-2,imgX+98,imgY+56,0xffd1bf95);
        g.fill(imgX-1,imgY-1,imgX+97,imgY+55,0xfffffcf0);
        if (image != null) {
            g.blit(image,imgX,imgY,96,54,0f,0f,SnapshotImage.NOTE_W,SnapshotImage.NOTE_H,
                    SnapshotImage.NOTE_W,SnapshotImage.NOTE_H);
        } else {
            g.fill(imgX,imgY,imgX+96,imgY+54,0xffe6ddbe);
            var empty = text("empty");
            g.drawString(font,empty,imgX+(96-font.width(empty))/2,imgY+23,0xff786c52,false);
        }
        int textWidth = imgX-x-24;
        var lines = font.split(Component.literal(line),textWidth);
        int yy = y + (h-40-lines.size()*11)/2 + 2;
        for (var row : lines) {
            g.drawString(font,row,x+17,yy,INK,false);
            yy += 11;
        }
        g.fill(x+16,y+h-21,x+w-12,y+h-20,0x5865756c);
        if (lost != null) {
            lost.draw(g,font,x+17,y+h-36,y+h-14,w-34);
            return;
        }
        String end = note.direction().getString();
        int right = imgX-8-font.width(end);
        String dim = font.plainSubstrByWidth(note.dimensionName().getString(),right-x-22);
        g.drawString(font,dim,x+17,y+h-36,0xff435453,false);
        g.drawString(font,end,right,y+h-36,0xff435453,false);
        g.drawString(font,note.coords(),x+17,y+h-14,INK,false);
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void renderBackground(GuiGraphics graphics) {}
}
