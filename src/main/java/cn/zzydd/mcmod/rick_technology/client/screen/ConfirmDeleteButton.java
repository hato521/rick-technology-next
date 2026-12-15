package cn.zzydd.mcmod.rick_technology.client.screen;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import java.util.function.BiConsumer;

/** Shared target-bound confirmation. The initial glyph identifies the action before it is armed. */
public final class ConfirmDeleteButton<T> extends Button {
    public static final int SIZE=18;
    private static final String[] BIN={"   ####   "," ######## ","          ","  ######  ","  # ## #  ",
            "  # ## #  ","  # ## #  ","  # ## #  ","  #    #  ","  ######  "};
    // Pixel arrows stay legible with resource packs that lack the repeat emoji.
    private static final String[] REPEAT={"       #    ","  #######   "," ##    ###  "," #     ##   "," #     #    ",
            "    #     # ","   ##     # ","  ###    ## ","   #######  ","    #       "};
    private final String[] initialGlyph;
    private final DeleteConfirmation<T> state;
    private final BiConsumer<T,Boolean> action;
    private final Tooltip initial,confirm;
    private final GlassControls.Hover hover=new GlassControls.Hover();
    private T target;
    private long revision;

    /** Callback receives false to arm and true to commit. Server permissions belong to the caller. */
    public ConfirmDeleteButton(int x,int y,Component label,DeleteConfirmation<T> state,BiConsumer<T,Boolean> action){
        this(x,y,label,state,action,BIN);
    }
    public static <T> ConfirmDeleteButton<T> forReset(int x,int y,Component label,DeleteConfirmation<T> state,BiConsumer<T,Boolean> action){
        return new ConfirmDeleteButton<>(x,y,label,state,action,REPEAT);
    }
    private ConfirmDeleteButton(int x,int y,Component label,DeleteConfirmation<T> state,BiConsumer<T,Boolean> action,String[] glyph){
        super(x,y,SIZE,SIZE,label,b->{},DEFAULT_NARRATION);
        initialGlyph=glyph;
        this.state=state;this.action=action;
        initial=Tooltip.create(label);
        confirm=Tooltip.create(Component.translatable("gui.rick_technology.repeat_action",label));
        setTooltip(initial);
        active=false;
    }
    public void bind(T value,long version){
        if(state.armed(target,revision) && !state.armed(value,version)) state.clear();
        target=value;revision=version;active=value!=null;
    }
    @Override public void onPress(){
        if(visible && active && target!=null)action.accept(target,state.click(target,revision));
    }
    @Override protected void renderWidget(GuiGraphics g,int mouseX,int mouseY,float partial) {
        if(!ConsoleAppearance.glass()){super.renderWidget(g,mouseX,mouseY,partial);return;}
        boolean hot=isHovered() || isFocused() && net.minecraft.client.Minecraft.getInstance().getLastInputType().isKeyboard();
        hover.draw(g,getX(),getY()+1,getWidth(),getHeight()-2,hot,active,
                state.armed(target,revision)?0xffff9b93:PortalConsole.activeAccent());
        renderString(g,net.minecraft.client.Minecraft.getInstance().font,0xfff0f4f5);
    }
    @Override public void renderString(GuiGraphics g,net.minecraft.client.gui.Font font,int color){
        boolean armed=state.armed(target,revision);
        setTooltip(armed?confirm:initial);
        if(armed){g.drawCenteredString(font,"?",getX()+getWidth()/2,getY()+(getHeight()-font.lineHeight)/2,0xFFFF5555);return;}
        int x=getX()+(getWidth()-initialGlyph[0].length())/2,y=getY()+(getHeight()-initialGlyph.length)/2;
        int tint=active?0xFFE4E4E4:0xFF777777;
        for(int j=0;j<initialGlyph.length;j++)for(int i=0;i<initialGlyph[j].length();i++)
            if(initialGlyph[j].charAt(i)=='#')g.fill(x+i,y+j,x+i+1,y+j+1,tint);
    }
}
