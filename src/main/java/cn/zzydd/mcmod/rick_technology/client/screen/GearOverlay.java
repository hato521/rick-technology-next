package cn.zzydd.mcmod.rick_technology.client.screen;

import net.minecraft.Util;
import cn.zzydd.mcmod.rick_technology.Diagnostics;
import java.io.UncheckedIOException;
import java.util.concurrent.ThreadLocalRandom;
import cn.zzydd.mcmod.rick_technology.client.api.PanelScroll;
import cn.zzydd.mcmod.rick_technology.client.render.PortalRenderer;
import cn.zzydd.mcmod.rick_technology.config.GearSettings;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import cn.zzydd.mcmod.rick_technology.network.FacePalette;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.*;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;
import java.util.*;
import java.util.function.*;

/** The same modal surface can cover a container or a plain Screen. Input is intercepted before slots. */
@Mod.EventBusSubscriber(modid="rick_technology",value=Dist.CLIENT)
public final class GearOverlay {
    public static final class Form {
        final List<Page> pages=new ArrayList<>();
        final BiConsumer<Map<String,String>,Consumer<String>> save;
        public Form(BiConsumer<Map<String,String>,Consumer<String>> save){this.save=save;}
        public Page page(String name){var p=new Page(name);pages.add(p);return p;}
    }
    public static final class Page {
        final String name; final List<Field> rows=new ArrayList<>();
        PortalGunTier paletteTier;

        Page(String name){this.name=name;}
        public void number(String id,String label,String tip,String current,String reset,double min,double max,boolean integer,boolean followServer){
            Field f=new Field(id,label,tip,current,reset);
            f.min=min;f.max=max;f.integer=integer;f.follow=followServer;rows.add(f);
        }
        public void choice(String id,String label,String tip,int current,int reset,String... names){
            Field f=new Field(id,label,tip,""+Mth.clamp(current,0,names.length-1),""+reset);
            f.names=names;rows.add(f);
        }
        /** Resolve hover text from the displayed draft, including unsaved changes and page resets. */
        public void choice(String id,String label,List<String> help,int current,int reset,String... names){
            if (help.size()!=names.length) throw new IllegalArgumentException("Expected one tooltip per option: "+id);
            choice(id,label,"",current,reset,names);
            Field f=rows.get(rows.size()-1);
            f.tip=()->help.get(Integer.parseInt(f.value));
        }
        public void text(String id,String label,String tip,String value,int limit,Predicate<String> valid){
            var f=new Field(id,label,tip,value,"");
            f.textValidator=valid; f.maxLength=limit; rows.add(f);
        }
        public void link(String label,String tip,Page destination){
            action(label,tip,()->{
                var overlay=INSTALLED.get(Minecraft.getInstance().screen);
                if(overlay==null || destination.rows.isEmpty())return;
                for(int i=0;i<overlay.views.size();i++)if(overlay.views.get(i).rows.contains(destination.rows.get(0))){
                    overlay.selectPage(i); return;
                }
            });
        }
        public void color(String id,String label,String tip,String value){
            var f=new Field(id,label,tip,value,"AUTO");f.color=true;rows.add(f);
        }
        public void action(String label,String tip,Runnable click){action(()->label,()->tip,()->true,click);}
        public void action(Supplier<String> label,Supplier<String> tip,BooleanSupplier enabled,Runnable click){
            var f=new Field(null,"","","","");f.action=click;f.label=label;f.tip=tip;f.enabled=enabled;rows.add(f);
        }
        public void action(Supplier<String> label,Supplier<String> tip,BooleanSupplier enabled,Runnable click,Supplier<net.minecraft.resources.ResourceLocation> icon){
            action(label,tip,enabled,click);rows.get(rows.size()-1).icon=icon;
        }
        public void enabled(String id,BooleanSupplier enabled){for(var f:rows)if(Objects.equals(f.id,id))f.enabled=enabled;}
    }
    private static final class Field {
        final String id,reset;
        String original;
        Supplier<String> label,tip;
        BooleanSupplier enabled=()->true;
        String value; String[] names; boolean integer,follow,color;double min,max,slider=Double.NaN;
        Runnable action;
        Predicate<String> textValidator;
        int maxLength=22;
        Supplier<net.minecraft.resources.ResourceLocation> icon;
        Field(String id,String label,String tip,String current,String reset){this.id=id;this.label=()->label;this.tip=()->tip;this.original=current;this.value=current;this.reset=reset;}
        boolean valid(){
            if(action!=null || names!=null)return true;
            if(textValidator!=null)return textValidator.test(value);
            if(color)return value.equalsIgnoreCase("AUTO")||value.matches("#[a-fA-F0-9]{6}");
            if(value.isEmpty())return follow;
            try{double n=integer?Integer.parseInt(value):Double.parseDouble(value);return Double.isFinite(n)&&n>=min&&n<=max;}
            catch(NumberFormatException ex){return false;}
        }
    }
    private record View(String title,List<Field> rows,PortalGunTier paletteTier){}
    private static final Map<Screen,GearOverlay> INSTALLED=new IdentityHashMap<>();
    private final PortalConsole frame;
    private final Supplier<Form> source;
    private final int gx,gy,left,top,width,height;
    private boolean target,pinned,hoverLock,saving,adminAtOpen;
    // Forge continues drawing the parent beneath a pushed screen. A close button can cover
    // the gear. Do not treat the pointer left there by the child as a fresh hover.
    private boolean waitForPointerExit;
    private double progress;
    private double categoryFrom;
    private long categoryStarted, lastDraw;
    private float sliderBlend;
    private long sampled=Util.getMillis(),leftGearAt=-1;
    private long pulseStart=-1000;
    private int pulseX,pulseY,pulseWidth,pulseHeight;
    private Form form;
    private List<View> views=List.of();
    private int page;
    private final PanelScroll categories=new PanelScroll();
    private final SelectorWheel categoryWheel=new SelectorWheel();
    private final Map<Integer,PanelScroll> positions=new HashMap<>();
    private final int navWidth;
    private String error="";
    private final Map<Field,EditBox> boxes=new IdentityHashMap<>();
    private final List<GlassControls.Hover> buttonHover=new ArrayList<>();
    private int nextButton, pointerX, pointerY;
    private EditBox focus;private Field dragged;
    private PortalColorPicker picker;
    private PaletteShelf shelf;
    private Field autoOption;
    private boolean autoAtOpen;
    private long changedAt = -1;
    private enum SaveMode { AUTO, MANUAL, LEAVE }
    private SaveMode closePending;
    private GearOverlay resizedTo;
    private GearOverlay(PortalConsole frame,Supplier<Form> source,int gx,int gy){
        this.frame=frame;this.source=source;this.gx=gx;this.gy=gy;
        width=Math.min(454,frame.width-12);
        left=Mth.clamp(gx+16-width,frame.left+4,frame.left+frame.width-width-4);
        navWidth=Mth.clamp(width/4,74,112);
        top=gy+17;height=Math.min(244,frame.top+frame.height-top-4);
    }
    public static void install(Screen screen,PortalConsole frame,Supplier<Form> form){
        var next=new GearOverlay(frame,form,frame.left+frame.width-23,frame.top+27);
        var old=INSTALLED.put(screen,next);
        if(old!=null)next.waitForPointerExit=old.waitForPointerExit;
        if(old!=null && old.target && !old.toolbar && old.adminAtOpen==GearPreferences.administrator()){
            // Screen.init rebuilds the frame on resize. Transfer drafts only for fields still offered.
            next.show();next.pinned=old.pinned;next.progress=old.progress;
            Map<String,Field> draft=new HashMap<>();
            for(var view:old.views)for(var field:view.rows)if(field.id!=null)draft.put(field.id,field);
            for(var view:next.views)for(var field:view.rows)if(draft.containsKey(field.id)){
                var previous=draft.get(field.id);
                field.value=previous.value;field.original=previous.original;
            }
            next.changedAt=old.changedAt;
            if(old.saving){
                old.resizedTo=next;next.saving=true;next.closePending=old.closePending;
            }
            for(int i=0;i<Math.min(next.views.size(),old.views.size());i++){
                if(!next.views.get(i).title.equals(old.views.get(i).title))continue;
                PanelScroll prev=old.positions.get(i);
                next.page=i;next.layoutScrolls();
                if(prev!=null)next.rowsScroll().offset(prev.offset());
            }
            next.selectPage(Math.min(old.page,next.views.size()-1));
            if(next.picker!=null && old.picker!=null){
                int layer=old.picker.layer;
                next.picker.select(layer,next.views.get(next.page).rows.get(layer).value);
            }
            if(next.shelf!=null && old.shelf!=null && old.shelf.editing()>=0){
                next.focus=next.shelf.rename(old.shelf.editing());
                if(next.focus!=null)next.focus.setValue(old.shelf.editor().getValue());
            }
        }
    }
    /** Optional toolbar providers can anchor their form to their own icon. */
    public static void showAt(Screen screen,PortalConsole frame,int x,int y,Supplier<Form> form){
        GearOverlay popup=new GearOverlay(frame,form,x,y);
        popup.restore=INSTALLED.put(screen,popup);popup.toolbar=true;popup.show();popup.pinned=true;
    }
    private boolean toolbar; private GearOverlay restore;
    public static boolean open(Screen screen){var v=INSTALLED.get(screen);return v!=null&&(v.target||v.progress>0);}
    public static boolean captures(Screen screen,double x,double y){var v=INSTALLED.get(screen);return v!=null&&(open(screen)||v.gear(x,y));}
    private boolean gear(double x,double y){return inside(x,y,gx,gy,16,16);}
    private static boolean inside(double x,double y,int l,int t,int w,int h){return x>=l&&x<l+w&&y>=t&&y<t+h;}
    private void show(){
        if(target)return;
        target=true;leftGearAt=-1;
        form=source.get();adminAtOpen=GearPreferences.administrator();
        var all=new ArrayList<View>();
        for(var p:form.pages)if(!p.rows.isEmpty())all.add(new View(p.name,List.copyOf(p.rows),p.paletteTier));
        positions.clear();categories.offset(0);
        views=List.copyOf(all);page=0;categoryFrom=0;categoryStarted=0;error="";changedAt=-1;closePending=null;
        autoAtOpen=GearPreferences.autoSettings();
        autoOption=null;
        for(var view:views)for(var field:view.rows)
            if(GearPreferences.AUTO_SETTINGS.equals(field.id))autoOption=field;
        buildEditors();
    }
    private boolean autoRequested(){
        // Turning off an enabled option must reach disk too.
        return autoOption==null ? autoAtOpen : "1".equals(autoOption.value)||!autoOption.original.equals(autoOption.value);
    }
    private void changed(){changedAt=Util.getMillis();error="";}
    private void dismiss(){
        if(!finishRename(true))return;
        if(autoRequested()||saving)save(SaveMode.LEAVE);else hide(false);
    }
    private void hide(boolean saved){
        changedAt=-1;closePending=null;target=false;pinned=false;hoverLock=true;leftGearAt=-1;saving=false;error="";
        categories.release();rowsScroll().release();
        if(picker!=null)picker.release();
        // The closing animation also renders the preview. Restore saved values before it starts.
        if(!saved)for(var view:views)for(var field:view.rows){field.value=field.original;field.slider=Double.NaN;}
        buildEditors();
    }
    private void sample(double mx,double my){
        long now=Util.getMillis();double step=Math.max(0,now-sampled)/(ConsoleAppearance.glass()?200.:160.);sampled=now;
        if(waitForPointerExit&&!inside(mx,my,gx-3,gy-3,22,22))waitForPointerExit=false;
        boolean hover=!waitForPointerExit&&gear(mx,my);
        if(!hover)hoverLock=false;
        if(hover&&!hoverLock&&!toolbar){if(!target)show();leftGearAt=-1;}
        if(target&&adminAtOpen!=GearPreferences.administrator()) {hide(false);form=null;progress=0;}
        if(target)checkPointer(mx,my,now);
        if(target && !saving && changedAt>=0 && autoRequested() && now-changedAt>=450
                && dragged==null && (picker==null||!picker.dragging()))save(SaveMode.AUTO);
        progress=Mth.clamp(progress+(target?step:-step),0,1);
        if(!target&&progress==0){form=null;boxes.clear();}
    }
    private void checkPointer(double mx,double my,long now){
        boolean panel=inside(mx,my,left,top,width,height);
        if(panel)pinned=true;
        // Keep an active drag captured outside the panel. Release starts a fresh grace period.
        if(gear(mx,my)||panel||categories.dragging()||rowsScroll().dragging()||dragged!=null
                ||picker!=null&&picker.dragging())leftGearAt=-1;
        else if(leftGearAt<0)leftGearAt=now;
        else if(now-leftGearAt>=500 && closePending==null){
            Diagnostics.debug("GEAR_POINTER_DISMISSED");
            dismiss();
        }
    }
    private int bodyLeft(){return left+navWidth+3;}
    private int bodyWidth(){return left+width-bodyLeft();}
    private int capacity(){return Math.max(1,(height-56)/25);}
    private int tabCapacity(){return Math.max(1,(height-28)/19);}
    private int tabY(int index){return top+22+(index-categories.offset())*19+categories.bounce();}
    private PanelScroll rowsScroll(){return positions.computeIfAbsent(page,unused->new PanelScroll());}
    private void layoutScrolls(){
        if(views.isEmpty())return;
        categories.layout(bodyLeft()-2,top+22,tabCapacity()*19,views.size(),tabCapacity());
        rowsScroll().layout(left+width-2,top+22,capacity()*25,views.get(page).rows.size(),capacity());
    }
    private void selectPage(int index){
        if(index<0 || index>=views.size())return;
        long now=Util.getMillis();
        categoryFrom=categoryPosition(now);
        categoryStarted=now;
        page=index;error="";layoutScrolls();
        if(page<categories.offset())categories.offset(page);
        if(page>=categories.offset()+tabCapacity())categories.offset(page-tabCapacity()+1);
        buildEditors();
    }
    private double categoryPosition(long now){
        double u=Math.max(0,1-(now-categoryStarted)/190.0);
        return page+(categoryFrom-page)*u*u*u;
    }
    private int rowY(int index){return top+22+(index-rowsScroll().offset())*25+rowsScroll().bounce();}
    private int editX(){return bodyLeft()+bodyWidth()/2;}
    private int editWidth(){return left+width-editX()-9;}
    private void buildEditors(){
        boxes.clear();focus=null;dragged=null;picker=null;shelf=null;
        if(views.isEmpty())return;
        layoutScrolls();
        var view=views.get(page);
        var rows=view.rows;
        if(view.paletteTier!=null){
            picker=new PortalColorPicker(view.paletteTier,bodyLeft(),top,bodyWidth(),height);
            picker.select(0,rows.get(0).value);
            shelf=new PaletteShelf(picker);
        }
        for(int i=0;i<rows.size();i++){
            var f=rows.get(i);
            if(f.id==null||f.names!=null)continue;
            int x=picker!=null?picker.boxX():editX()+(f.color?16:0);
            var box=GlassControls.field(Minecraft.getInstance().font,x,rowY(i)+2,left+width-9-x,17,Component.literal(f.label.get()));
            int layer=i;
            box.setMaxLength(f.maxLength);box.setValue(f.value);box.setResponder(v->{
                if(!f.value.equals(v)){f.value=v;changed();}
                // Typing synchronizes the handles. Dragging keeps its continuous HSV, even at black or gray.
                if(picker!=null&&picker.layer==layer&&!picker.dragging()&&f.valid())picker.select(layer,v);
            });
            if(f.follow)box.setHint(Component.literal("跟随服务器"));
            box.setEditable(f.enabled.getAsBoolean());boxes.put(f,box);
        }
    }

    private void reset(){
        for(var f:views.get(page).rows)if(f.id!=null&&f.enabled.getAsBoolean())f.value=f.reset;
        buildEditors();changed();
    }
    private void clickFeedback(int x,int y,int w,int h){
        pulseX=x;pulseY=y;pulseWidth=w;pulseHeight=h;
        Minecraft.getInstance().getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK,1.0F));
        pulseStart=Util.getMillis();
    }
    private void save(SaveMode mode){
        if(mode!=SaveMode.AUTO)closePending=mode;
        if(saving)return;
        changedAt=-1;
        var edits=new LinkedHashMap<String,String>();
        for(int n=0;n<views.size();n++)for(var field:views.get(n).rows){
            if(field.id==null||!field.enabled.getAsBoolean())continue;
            if(!field.valid()){
                if(mode==SaveMode.LEAVE){
                    notifyPlayer("设置未保存："+field.label.get()+"无效");
                    hide(false);
                }else if(mode==SaveMode.MANUAL){
                    selectPage(n);rowsScroll().offset(views.get(n).rows.indexOf(field));buildEditors();
                    error=field.label.get()+"：输入无效";
                }
                closePending=null;
                return;
            }
            if(field.value.equals(field.original))continue;
            String value=field.color?field.value.toUpperCase(Locale.ROOT):field.value;
            if(!value.equals(field.original))edits.put(field.id,value);
        }
        if(edits.isEmpty()){
            if(mode!=SaveMode.AUTO){
                if(mode==SaveMode.MANUAL){
                    // Renew the button pulse when a slow server finally confirms the save.
                    pulseStart=Util.getMillis();
                    notifyPlayer("设置已保存");
                }
                hide(true);
            }
            return;
        }
        saving=true;
        var submitting=form;
        var snapshot=Map.copyOf(edits);
        Diagnostics.debug("GEAR_SAVE mode={} fields={}",mode,snapshot.size());
        submitting.save.accept(snapshot,message->{
            if(target && form==submitting)acknowledge(snapshot,message);
        });
    }
    private void acknowledge(Map<String,String> submitted,String message){
        if(resizedTo!=null){resizedTo.acknowledge(submitted,message);return;}
        saving=false;
        if(!target)return;
        var closing=closePending;
        closePending=null;
        if(!message.isEmpty()){
            error=message;
            if(closing==SaveMode.LEAVE){notifyPlayer(message);hide(false);}
            return;
        }
        // A slow reply acknowledges only the snapshot sent. Later edits stay dirty.
        for(var view:views)for(var field:view.rows){
            if(field.id!=null && submitted.containsKey(field.id))field.original=submitted.get(field.id);
        }
        if(closing!=null)save(closing);
    }
    private static void notifyPlayer(String message){
        var player=Minecraft.getInstance().player;
        if(player!=null)player.displayClientMessage(Component.literal(message),true);
    }
    private boolean finishRename(boolean commit){
        if(shelf==null||shelf.editing()<0)return true;
        try{shelf.finishRename(commit);focus=null;return true;}
        catch(UncheckedIOException ex){paletteFailure(ex);return false;}
    }
    private void paletteFailure(UncheckedIOException ex){
        Diagnostics.error("Cannot save palette preset",ex);error="本机配色保存失败";
    }
    private int actionY(){return rowY(2)+24;}
    private int actionWidth(){return (left+width-9-picker.rowX()-3)/2;}
    private void useColors(List<String> colors){
        var fields=views.get(page).rows;
        for(int i=0;i<3;i++)boxes.get(fields.get(i)).setValue(colors.get(i));
        picker.select(picker.layer,fields.get(picker.layer).value);
    }
    private void randomize(Field field){
        int rgb=ThreadLocalRandom.current().nextInt(0x1000000);
        boxes.get(field).setValue(String.format(Locale.ROOT,"#%06X",rgb));
    }
    private boolean paletteClick(double mx,double my,int button){
        int slot=shelf.hit(mx,my);
        if(slot>=0){
            if(button==1){
                focus=shelf.rename(slot);
            }else if(button==0 && shelf.occupied(slot))useColors(shelf.triple(slot));
            else return true;
            clickFeedback(shelf.left(slot),shelf.top(slot),shelf.width(slot),PaletteShelf.HEIGHT);
            return true;
        }
        if(button!=0)return false;
        int x=picker.rowX(),y=actionY(),w=actionWidth();
        var layers=views.get(page).rows;
        for(int i=0;i<layers.size();i++){
            int row=rowY(i)+1;
            if(inside(mx,my,x,row,PortalColorPicker.RANDOM_WIDTH,19)){
                var field=layers.get(i);
                picker.select(i,field.value);
                randomize(field);
                clickFeedback(x,row,PortalColorPicker.RANDOM_WIDTH,19);return true;
            }
        }
        if(inside(mx,my,x,y,w,17)){
            layers.forEach(this::randomize);
            clickFeedback(x,y,w,17);return true;
        }
        x+=w+3;
        if(!inside(mx,my,x,y,w,17))return false;
        int empty=shelf.firstEmpty();
        if(empty>=0)storePalette(empty);
        else error="已保存 6 组配色，无法新增配色保存";
        clickFeedback(x,y,w,17);return true;
    }
    private void storePalette(int slot){
        var colors=views.get(page).rows.stream().map(f->f.value).toList();
        if(!PaletteShelf.valid(colors)){error="请先填入有效的三色";return;}
        try{shelf.store(slot,colors);error="";}
        catch(UncheckedIOException ex){paletteFailure(ex);}
    }
    private boolean click(double mx,double my,int button){
        if(target && closePending!=null)return true;
        if(target && shelf!=null && shelf.editing()>=0){
            int deleteSlot=shelf.deleteAt(mx,my);
            if(button==0 && deleteSlot>=0){
                try{
                    if(deleteSlot!=shelf.editing() && !finishRename(true))return true;
                    shelf.delete(deleteSlot);
                    finishRename(false);error="";
                    clickFeedback(shelf.left(deleteSlot),shelf.top(deleteSlot),shelf.width(deleteSlot),PaletteShelf.HEIGHT);
                }catch(UncheckedIOException ex){paletteFailure(ex);}
                return true;
            }
            if(button==0 && shelf.editor()!=null && shelf.hit(mx,my)==shelf.editing()){
                shelf.editor().mouseClicked(mx,my,button);return true;
            }
            if(!finishRename(true))return true;
        }
        if(gear(mx,my)){
            if(button==0){
                clickFeedback(gx,gy,16,16);
                if(target&&pinned){dismiss();}
                else{if(!target)show();pinned=true;}
            }
            return true;
        }
        if(!target)return progress>0;
        if(!inside(mx,my,left,top,width,height)){dismiss();return true;}
        double reveal=1-Math.pow(1-progress,3);
        if(ConsoleAppearance.glass() && (mx<left+width-(16+(width-16)*reveal) || my>=top+12+(height-12)*reveal))return true;
        if(views.isEmpty())return true;
        if(button!=0 && !(button==1 && shelf!=null && shelf.hit(mx,my)>=0))return true;
        pinned=true;leftGearAt=-1;
        if(focus!=null){focus.setFocused(false);focus=null;}
        if(shelf!=null && paletteClick(mx,my,button))return true;
        if(button!=0)return true;
        if(categories.press(mx,my)||rowsScroll().press(mx,my))return true;
        if(mx<bodyLeft()){
            for(int i=categories.offset();i<Math.min(views.size(),categories.offset()+tabCapacity());i++){
                int y=tabY(i);
                if(inside(mx,my,left+4,y,navWidth-10,17)){
                    clickFeedback(left+4,y,navWidth-10,17);selectPage(i);break;
                }
            }
            return true;
        }
        if(inside(mx,my,left+width-59,top+height-22,52,17)){clickFeedback(left+width-59,top+height-22,52,17);save(SaveMode.MANUAL);return true;}
        if(inside(mx,my,left+width-143,top+height-22,80,17)){clickFeedback(left+width-143,top+height-22,80,17);reset();return true;}
        var rows=views.get(page).rows;
        if(picker!=null){
            if(picker.press(mx,my)){
                clickFeedback((int)mx-2,(int)my-2,5,5);
                updateColor(mx,my);
                return true;
            }
            if(mx<picker.rowX())return true;
        }
        for(int i=rowsScroll().offset();i<Math.min(rows.size(),rowsScroll().offset()+capacity());i++){
            var f=rows.get(i);
            if(!inside(mx,my,bodyLeft()+4,rowY(i),bodyWidth()-12,21)||!f.enabled.getAsBoolean())continue;
            if(f.action!=null){clickFeedback(bodyLeft()+5,rowY(i),bodyWidth()-14,19);f.action.run();}
            else if(f.names!=null){
                clickFeedback(editX(),rowY(i),editWidth(),19);
                if(f.names.length==2){
                    f.value=""+(1-Integer.parseInt(f.value));changed();
                    if(f==autoOption)save(SaveMode.AUTO);
                }
                else {dragged=f;slide(f,mx);}
            }else {
                var box=boxes.get(f);
                if(picker!=null){
                    if(picker.layer!=i)picker.select(i,f.value);
                    if(mx<box.getX())clickFeedback(picker.labelX(),rowY(i)+1,PortalColorPicker.LABEL_WIDTH,19);
                }
                box.setY(rowY(i)+2);
                if(box.mouseClicked(mx,my,button)){clickFeedback(box.getX(),box.getY(),box.getWidth(),box.getHeight());box.setFocused(true);focus=box;}
            }
            break;
        }
        return true;
    }
    private void updateColor(double mx,double my){
        var field=views.get(page).rows.get(picker.layer);
        var value=picker.pick(mx,my);
        if(!field.value.equals(value))boxes.get(field).setValue(value);
    }
    private void slide(Field field,double mx){
        double normalized=Mth.clamp((mx-editX()-4)/(editWidth()-8),0.,1.);
        field.slider=normalized;
        String value=""+(int)Math.round(normalized*(field.names.length-1));
        if(!value.equals(field.value)){field.value=value;changed();}
    }
    private static void drawPulse(GuiGraphics g,int x,int y,int w,int h,float glow){
        g.renderOutline(x-1,y-1,w+2,h+2,Math.round(255*glow)<<24|0x65ff88);
        g.renderOutline(x-2,y-2,w+4,h+4,Math.round(110*glow)<<24|0x65ff88);
    }
    private void draw(GuiGraphics g,int mx,int my,float dt,boolean foreground){
        nextButton=0;pointerX=mx;pointerY=my;
        if(foreground)sample(mx,my);
        else {
            waitForPointerExit=true;
            sampled=Util.getMillis();
        }
        long now=Util.getMillis();
        sliderBlend=(float)(1-Math.exp(-Math.min(200,now-lastDraw)/52.0));lastDraw=now;
        if(foreground&&toolbar&&!target&&progress==0){
            var screen=Minecraft.getInstance().screen;
            if(restore==null)INSTALLED.remove(screen);else INSTALLED.put(screen,restore);
            return;
        }
        var font=Minecraft.getInstance().font;
        boolean glass=ConsoleAppearance.glass();
        g.pose().pushPose();g.pose().translate(0,0,420);
        if(!toolbar){
            boolean hot=foreground&&!waitForPointerExit&&gear(mx,my);
            if(glass)GlassMaterial.panel(g,gx,gy,16,16,7,frame.accent,hot||target?.85f:.25f);
            else ClassicGearPaint.trigger(g,gx,gy,hot);
            icon(g,gx+3,gy+3);
        }
        float glow=Mth.clamp(1-(Util.getMillis()-pulseStart)/380f,0,1);
        if(glow>0 && (pulseX==gx && pulseY==gy || !target))drawPulse(g,gx,gy,16,16,glow);
        if(progress==0||form==null||views.isEmpty()){g.pose().popPose();return;}
        double eased=1-Math.pow(1-progress,3);
        int shownW=glass?(int)Math.round(16+(width-16)*eased):Math.max(1,(int)(width*eased));
        int shownH=glass?(int)Math.round(12+(height-12)*eased):Math.max(1,(int)(height*eased));
        g.fill(frame.left+2,gy+16,frame.left+frame.width-2,frame.top+frame.height-2,((int)(55*eased))<<24);
        // Animate the lens silhouette from its button while text and hit targets keep their integral GUI grid.
        if(glass)GlassMaterial.popup(g,left+width-shownW,top,shownW,shownH,10,frame.accent,.32f);
        g.enableScissor(left+width-shownW,top,left+width,top+shownH);
        if(glass){
            PortalConsole.tint(g,left+3,top+3,navWidth-2,height-6,0x6712212a);
            g.fill(bodyLeft()-1,top+8,bodyLeft(),top+height-8,0x546e8792);
        }else ClassicGearPaint.popup(g,left,top,width,height,bodyLeft());
        g.drawString(font,"设置分类",left+7,top+7,PortalConsole.MUTED,false);
        int selectionY=tabY(0)+(int)Math.round(categoryPosition(now)*19);
        g.enableScissor(left+2,top+20,bodyLeft(),top+height-4);
        if(glass)PortalConsole.tint(g,left+4,selectionY,navWidth-10,17,0xb44d6872);
        for(int i=categories.offset();i<Math.min(views.size(),categories.offset()+tabCapacity());i++){
            int y=tabY(i);
            if(!glass){
                button(g,left+4,y,navWidth-10,17,views.get(i).title,true);
                if(i==page)g.renderOutline(left+4,y,navWidth-10,17,PortalConsole.GLOW);
                continue;
            }
            if(i!=page && inside(mx,my,left+4,y,navWidth-10,17))
                PortalConsole.tint(g,left+4,y,navWidth-10,17,0x69415663);
            var caption=font.plainSubstrByWidth(views.get(i).title,navWidth-18);
            g.drawString(font,caption,left+9,y+5,i==page?0xfff6ffff:PortalConsole.TEXT,false);
        }
        g.disableScissor();
        categories.draw(g);
        var view=views.get(page);
        g.drawCenteredString(font,view.title,bodyLeft()+bodyWidth()/2,top+7,PortalConsole.TEXT);
        String tip="";
        if(picker!=null)picker.draw(g);
        g.enableScissor(bodyLeft(),top+19,left+width-2,top+height-29);
        for(int i=rowsScroll().offset();i<Math.min(view.rows.size(),rowsScroll().offset()+capacity());i++){
            var f=view.rows.get(i);int y=rowY(i);
            if(boxes.containsKey(f))boxes.get(f).setY(y+2);
            boolean enabled=f.enabled.getAsBoolean();
            if(picker!=null){
                button(g,picker.rowX(),y+1,PortalColorPicker.RANDOM_WIDTH,19,"随机",true);
                int x=picker.labelX();
                g.fill(x,y+1,x+PortalColorPicker.LABEL_WIDTH,y+20,PortalConsole.INSET);
                g.renderOutline(x,y+1,PortalColorPicker.LABEL_WIDTH,19,i==picker.layer?PortalConsole.GLOW:PortalConsole.EDGE);
                g.fill(x+4,y+5,x+14,y+15,0xff000000|picker.swatch(i,f.value));
                g.drawString(font,f.label.get(),x+16,y+6,PortalConsole.TEXT,false);
                boxes.get(f).render(g,mx,my,dt);
            }else if(f.action!=null){
                String label=f.label.get();
                if(label.startsWith("●")||label.equals("▰")){
                    button(g,bodyLeft()+5,y,bodyWidth()-14,19,"",enabled);
                    int cx=bodyLeft()+bodyWidth()/2,cy=y+9;
                    if(label.startsWith("●")){int red=label.length()>1?(int)(160+65*Math.sin(Util.getMillis()/320.)):212;disk(g,cx,cy,5,enabled?0xff000000|red<<16|0x3434:0xff7c7777);}
                    else {g.fill(cx-6,cy-2,cx+7,cy+5,0xffd8bb76);g.fill(cx-6,cy-5,cx,cy-1,0xffe7cc8d);}
                }else {
                    button(g,bodyLeft()+5,y,bodyWidth()-14,19,label,enabled);
                    if(f.icon!=null){var icon=f.icon.get();if(icon!=null)g.blit(icon,bodyLeft()+9,y+4,0,0,11,11,11,11);}
                }
            }else{
                g.drawString(font,font.plainSubstrByWidth(f.label.get(),editX()-bodyLeft()-10),bodyLeft()+5,y+5,enabled?PortalConsole.TEXT:PortalConsole.MUTED,false);
                if(f.names!=null)slider(g,f,y);
                else{
                    if(f.color){int rgb=cn.zzydd.mcmod.rick_technology.config.GearSettings.rgb(f.value);
                        g.fill(editX(),y+3,editX()+13,y+16,rgb<0?PortalConsole.INSET:0xff000000|rgb);
                        g.renderOutline(editX(),y+3,13,13,PortalConsole.EDGE);
                        if(rgb<0)g.drawCenteredString(font,"A",editX()+7,y+5,PortalConsole.MUTED);
                    }
                    var box=boxes.get(f);box.setEditable(enabled);box.render(g,mx,my,dt);
                }
            }
            if((picker==null||mx>=picker.rowX())&&inside(mx,my,bodyLeft()+4,y,bodyWidth()-12,21))tip=f.tip.get();
            if(picker!=null && inside(mx,my,picker.rowX(),y+1,PortalColorPicker.RANDOM_WIDTH,19))tip="只随机"+f.label.get()+"。";
        }
        if(shelf!=null){
            int x=picker.rowX(),y=actionY(),w=actionWidth();
            button(g,x,y,w,17,"全随机",true);
            button(g,x+w+3,y,w,17,"保存配色",true);
            shelf.draw(g,mx,my,dt);
            int slot=shelf.hit(mx,my);
            if(slot>=0 && shelf.editing()<0)
                tip=shelf.occupied(slot)?"左键填入三色，右键改名或删除。":"点“保存配色”收藏当前三色。";
            if(inside(mx,my,x,y,w,17))tip="同时随机底色、卷纹和高光。";
            if(inside(mx,my,x+w+3,y,w,17))tip=shelf.firstEmpty()<0?"已保存 6 组配色，无法新增配色保存。":"收藏当前三色到第一个空位。";
        }
        preview(g,view);
        g.disableScissor();
        rowsScroll().draw(g);
        if(!error.isEmpty())g.drawString(font,font.plainSubstrByWidth(error,bodyWidth()-15),bodyLeft()+5,top+height-36,0xffff9b88,false);
        button(g,left+width-143,top+height-22,80,17,"重置当前分类",!saving);
        button(g,left+width-59,top+height-22,52,17,saving?"保存中":"保存",!saving);
        if(glow>0 && (pulseX!=gx || pulseY!=gy))drawPulse(g,pulseX,pulseY,pulseWidth,pulseHeight,glow);
        g.disableScissor();
        if(target&&progress>=1&&!tip.isEmpty()&&dragged==null&&(picker==null||!picker.dragging()))g.renderTooltip(font,font.split(Component.literal(tip),Math.min(236,g.guiWidth()-18)),mx,my);
        g.pose().popPose();
    }
    private void preview(GuiGraphics g,View view){
        if(picker!=null){
            var rows=view.rows;
            var palette=new FacePalette(GearSettings.rgb(rows.get(0).value),GearSettings.rgb(rows.get(1).value),
                    GearSettings.rgb(rows.get(2).value));
            int previewTop=actionY()+21,previewBottom=top+height-38;
            int cy=(previewTop+previewBottom)/2;
            int radius=Math.max(1,Math.min(22,previewBottom-cy));
            g.drawString(Minecraft.getInstance().font,"门面预览",picker.rowX()+3,cy-4,PortalConsole.MUTED,false);
            PortalRenderer.preview(g,(picker.boxX()+left+width-9)/2,cy,radius,view.paletteTier,palette,1,1,false);
            return;
        }
        var colors=view.rows.stream().filter(f->f.color).toList();if(colors.size()!=3)return;
        var tier=switch(colors.get(0).id.split("\\.")[0]){
            case "PROTOTYPE"->PortalGunTier.PROTOTYPE;case "EVIL_MORTY"->PortalGunTier.EVIL_MORTY;default->PortalGunTier.RICK;
        };
        int[] shades=new int[3];
        for(int i=0;i<3;i++){
            int rgb=GearSettings.rgb(colors.get(i).value);
            shades[i]=rgb>=0?rgb:PortalColorPicker.originalSwatch(tier,i);
        }
        for(int y=-11;y<=11;y++)for(int x=-11;x<=11;x++)if(x*x+y*y<=121){
            double phase=Math.sin(Math.sqrt(x*x+y*y)*1.1+3*Math.atan2(y,x)+Util.getMillis()*.0018);
            int shade=phase>.93?2:phase>.25?1:0;
            int px=left+width/2+x,py=rowY(3)+9+y;g.fill(px,py,px+1,py+1,0xff000000|shades[shade]);
        }
    }
    private static void icon(GuiGraphics g,int x,int y){
        String[] mask={"   ##     "," # #### # "," ######## ","  ##  ##  ","###    ###","###    ###","  ##  ##  "," ######## "," # #### # ","    ##    "};
        for(int r=0;r<mask.length;r++)for(int c=0;c<10;c++)if(mask[r].charAt(c)=='#')g.fill(x+c,y+r,x+c+1,y+r+1,PortalConsole.TEXT);
    }
    private static void disk(GuiGraphics g,int cx,int cy,int radius,int color){
        for(int dy=-radius;dy<=radius;dy++){int span=(int)Math.sqrt(radius*radius-dy*dy);g.fill(cx-span,cy+dy,cx+span+1,cy+dy+1,color);}
    }
    private void button(GuiGraphics g,int x,int y,int w,int h,String label,boolean enabled){
        if(ConsoleAppearance.glass()){
            if(nextButton==buttonHover.size())buttonHover.add(new GlassControls.Hover());
            buttonHover.get(nextButton++).draw(g,x,y,w,h,target&&inside(pointerX,pointerY,x,y,w,h),enabled,frame.accent);
        }else ClassicGearPaint.button(g,x,y,w,h,false);
        var font=Minecraft.getInstance().font;
        String caption=font.plainSubstrByWidth(label,w-3);
        g.drawString(font,caption,x+(w-font.width(caption))/2,y+(h-8)/2,enabled?PortalConsole.TEXT:PortalConsole.MUTED,false);
    }
    private void slider(GuiGraphics g,Field f,int y){
        int index=Integer.parseInt(f.value),x=editX()+4,end=left+width-13;
        double goal=(double)index/(f.names.length-1);
        if(Double.isNaN(f.slider))f.slider=goal;
        else if(dragged!=f)f.slider+=sliderBlend*(goal-f.slider);
        int thumb=x+(int)Math.round((end-x)*f.slider);
        g.drawCenteredString(Minecraft.getInstance().font,f.names[index],(x+end)/2,y,PortalConsole.TEXT);
        int cy=y+15;
        disk(g,x,cy,2,PortalConsole.GLOW);disk(g,end,cy,2,PortalConsole.EDGE);
        g.fill(x,cy-2,end,cy+3,PortalConsole.EDGE);g.fill(x,cy-2,thumb,cy+3,PortalConsole.GLOW);disk(g,thumb,cy,4,0xffe6eff0);
    }
    @SubscribeEvent public static void render(ScreenEvent.Render.Post e){
        var s=INSTALLED.get(e.getScreen());
        if(s!=null)s.draw(e.getGuiGraphics(),e.getMouseX(),e.getMouseY(),e.getPartialTick(),e.getScreen()==Minecraft.getInstance().screen);
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void mouse(ScreenEvent.MouseButtonPressed.Pre e){var s=INSTALLED.get(e.getScreen());if(s!=null&&s.click(e.getMouseX(),e.getMouseY(),e.getButton()))e.setCanceled(true);}
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void drag(ScreenEvent.MouseDragged.Pre e){
        var s=INSTALLED.get(e.getScreen());if(s==null||!open(e.getScreen()))return;
        if(e.getMouseButton()==0){
            if(s.categories.drag(e.getMouseX(),e.getMouseY()) || s.rowsScroll().drag(e.getMouseX(),e.getMouseY())){e.setCanceled(true);return;}
            if(s.picker!=null&&s.picker.dragging())s.updateColor(e.getMouseX(),e.getMouseY());
            else if(s.dragged!=null)s.slide(s.dragged,e.getMouseX());
        }
        e.setCanceled(true);
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void release(ScreenEvent.MouseButtonReleased.Pre e){
        var s=INSTALLED.get(e.getScreen());if(s==null||!open(e.getScreen()))return;
        if(e.getButton()==0){
            s.categories.release();s.rowsScroll().release();s.dragged=null;if(s.picker!=null)s.picker.release();
            if(s.target)s.checkPointer(e.getMouseX(),e.getMouseY(),Util.getMillis());
        }
        e.setCanceled(true);
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void scroll(ScreenEvent.MouseScrolled.Pre e){
        var s=INSTALLED.get(e.getScreen());
        if(s==null||!open(e.getScreen()))return;
        if(s.target && s.closePending==null && inside(e.getMouseX(),e.getMouseY(),s.left,s.top,s.width,s.height)){
            boolean onCategories=e.getMouseX()<s.bodyLeft();
            int steps=s.categoryWheel.steps(onCategories?s:null,e.getScrollDelta());
            if(onCategories){
                if(steps!=0 && !s.views.isEmpty() && e.getMouseY()>=s.top+20
                        && !s.categories.dragging() && s.dragged==null && (s.picker==null||!s.picker.dragging())){
                    int next=Math.floorMod(s.page+steps%s.views.size(),s.views.size());
                    if(next!=s.page && s.finishRename(true))s.selectPage(next);
                }
            }
            else if(e.getMouseY()>=s.top+19 && e.getMouseY()<s.top+s.height-29 && s.rowsScroll().wheel(e.getScrollDelta())){
                if(s.focus!=null){s.focus.setFocused(false);s.focus=null;}
            }
        }
        e.setCanceled(true);
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void key(ScreenEvent.KeyPressed.Pre e){
        var s=INSTALLED.get(e.getScreen());if(s==null||!open(e.getScreen()))return;
        if(s.closePending!=null){e.setCanceled(true);return;}
        int key=e.getKeyCode();
        if(s.shelf!=null && s.shelf.editing()>=0 && (key==GLFW.GLFW_KEY_ESCAPE||key==GLFW.GLFW_KEY_ENTER||key==GLFW.GLFW_KEY_KP_ENTER))
            s.finishRename(key!=GLFW.GLFW_KEY_ESCAPE);
        else if(key==GLFW.GLFW_KEY_ESCAPE){if(s.target)s.dismiss();else return;}
        else if(s.focus!=null)s.focus.keyPressed(e.getKeyCode(),e.getScanCode(),e.getModifiers());
        e.setCanceled(true);
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void typed(ScreenEvent.CharacterTyped.Pre e){
        var s=INSTALLED.get(e.getScreen());if(s==null||!open(e.getScreen()))return;
        if(s.closePending==null && s.focus!=null)s.focus.charTyped(e.getCodePoint(),e.getModifiers());e.setCanceled(true);
    }
    @SubscribeEvent public static void closed(ScreenEvent.Closing e){
        var overlay=INSTALLED.remove(e.getScreen());
        if(overlay!=null && overlay.target)overlay.dismiss();
    }
}
