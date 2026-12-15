package cn.zzydd.mcmod.rick_technology.client.screen;

import it.unimi.dsi.fastutil.booleans.BooleanConsumer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public final class ClearConfirmScreen extends Screen {
    private static final int PANEL_WIDTH = 240;
    private static final int PANEL_HEIGHT = 100;
    private final BooleanConsumer callback;
    private final Component message;
    private boolean resolved;

    public ClearConfirmScreen(BooleanConsumer callback, Component title, Component message) {
        super(title);
        this.callback = callback;
        this.message = message;
    }

    @Override
    protected void init() {
        int left = (width - PANEL_WIDTH) / 2;
        int top = (height - PANEL_HEIGHT) / 2;
        addRenderableWidget(GlassControls.button(left+28,top+66,82,20,Component.translatable("gui.yes"),button->resolve(true)));
        addRenderableWidget(GlassControls.button(left+130,top+66,82,20,Component.translatable("gui.no"),button->resolve(false)));
    }

    private void resolve(boolean confirmed) {
        if (resolved) return;
        resolved = true;
        callback.accept(confirmed);
    }

    @Override
    public void onClose() {
        resolve(false);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        int left = (width - PANEL_WIDTH) / 2;
        int top = (height - PANEL_HEIGHT) / 2;
        if(ConsoleAppearance.glass()){
            PortalConsole.backdrop(graphics);
            graphics.fill(0, 0, width, height, 0x62061219);
            GlassMaterial.popup(graphics,left,top,PANEL_WIDTH,PANEL_HEIGHT,12,0xffc0e2e5,.65f);
        }else ClassicConsole.dialog(graphics,width,height,left,top,PANEL_WIDTH,PANEL_HEIGHT);
        graphics.drawCenteredString(font, title, width / 2, top + 14, 0xFFFFFFFF);
        graphics.drawCenteredString(font, font.plainSubstrByWidth(message.getString(), PANEL_WIDTH - 24),
                width / 2, top + 38, 0xFFB9CED7);
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public void renderBackground(GuiGraphics graphics) {
        // This screen renders the same clear dim layer and panel style as the waypoint screens.
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
