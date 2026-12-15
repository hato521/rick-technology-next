package cn.zzydd.mcmod.rick_technology.client.screen;

import cn.zzydd.mcmod.rick_technology.block.entity.SubAetherEmitterBlockEntity;
import cn.zzydd.mcmod.rick_technology.block.entity.EmitterRedstoneMode;
import cn.zzydd.mcmod.rick_technology.menu.SubAetherEmitterMenu;
import cn.zzydd.mcmod.rick_technology.network.SetEmitterRadiusPayload;
import cn.zzydd.mcmod.rick_technology.network.ModNetworking;
import cn.zzydd.mcmod.rick_technology.util.EnergyFormat;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

public final class SubAetherEmitterScreen extends AbstractContainerScreen<SubAetherEmitterMenu> {
    private EditBox radiusInput;
    private Button confirmButton;
    private Button redstoneButton;
    private EmitterRedstoneMode selectedRedstoneMode;
    private int confirmFeedbackTicks;

    public SubAetherEmitterScreen(SubAetherEmitterMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 230;
        imageHeight = 178;
    }

    @Override
    protected void init() {
        super.init();
        radiusInput = new EditBox(font, leftPos + 71, topPos + 68, 72, 18, Component.empty());
        radiusInput.setMaxLength(4);
        radiusInput.setFilter(text -> text.isEmpty() || text.matches("\\d+"));
        radiusInput.setValue(Integer.toString(menu.radius()));
        addRenderableWidget(radiusInput);
        selectedRedstoneMode = EmitterRedstoneMode.byId(menu.redstoneMode());
        redstoneButton = addRenderableWidget(Button.builder(redstoneLabel(), button -> cycleRedstoneMode())
                .bounds(leftPos + 25, topPos + 111, 180, 20).build());
        confirmButton = addRenderableWidget(Button.builder(
                Component.translatable("gui.rick_technology.confirm"), button -> confirm())
                .bounds(leftPos + 74, topPos + 143, 82, 20).build());
    }

    private void cycleRedstoneMode() {
        selectedRedstoneMode = selectedRedstoneMode.next();
        redstoneButton.setMessage(redstoneLabel());
    }

    private Component redstoneLabel() {
        return Component.translatable("gui.rick_technology.redstone_control",
                Component.translatable("gui.rick_technology.redstone_" + selectedRedstoneMode.name().toLowerCase()));
    }

    private void confirm() {
        try {
            ModNetworking.channel().sendToServer(new SetEmitterRadiusPayload(
                    menu.pos(), Integer.parseInt(radiusInput.getValue()), selectedRedstoneMode.ordinal()));
            setFocused(null);
            confirmButton.setMessage(Component.translatable("gui.rick_technology.submitted"));
            confirmFeedbackTicks = 20;
        } catch (NumberFormatException ignored) {
            if (minecraft != null && minecraft.player != null) minecraft.player.displayClientMessage(
                    Component.translatable("message.rick_technology.invalid_radius"), true);
        }
    }

    public void acceptServerSettings(int radius, int redstoneMode) {
        radiusInput.setValue(Integer.toString(radius));
        selectedRedstoneMode = EmitterRedstoneMode.byId(redstoneMode);
        redstoneButton.setMessage(redstoneLabel());
        setFocused(null);
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        if (confirmFeedbackTicks > 0 && --confirmFeedbackTicks == 0) {
            confirmButton.setMessage(Component.translatable("gui.rick_technology.confirm"));
        }
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        int x = leftPos;
        int y = topPos;
        graphics.fill(x, y, x + imageWidth, y + imageHeight, 0xF0131B22);
        graphics.fill(x + 3, y + 3, x + imageWidth - 3, y + imageHeight - 3, 0xFF24343D);
        graphics.fill(x + 43, y + 32, x + 212, y + 48, 0xFF10191E);
        int fill = (int) ((long) 165 * menu.energy() / menu.tier().capacity());
        graphics.fill(x + 45, y + 34, x + 45 + fill, y + 46, 0xFF50E88A);
        graphics.fill(x + 14, y + 57, x + 216, y + 59, 0xFF4F7786);
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.drawString(font, title, 12, 10, 0xFFFFFFFF, false);
        graphics.drawString(font, Component.translatable("gui.rick_technology.energy"),
                18, 36, 0xFFFFFFFF, true);
        graphics.drawString(font, Component.translatable("gui.rick_technology.energy_value",
                        EnergyFormat.compact(menu.energy()),
                        EnergyFormat.compact(menu.tier().capacity())),
                47, 36, 0xFFFFFFFF, true);
        graphics.drawString(font, Component.translatable("gui.rick_technology.shield_radius"), 25, 72, 0xFFFFFFFF, false);
        graphics.drawString(font, Component.translatable("gui.rick_technology.blocks"), 147, 72, 0xFFFFFFFF, false);
        graphics.drawString(font, Component.translatable("gui.rick_technology.current_cost",
                        EnergyFormat.compact(menu.energyCost())),
                25, 94, 0xFFFFFFFF, true);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics);
        super.render(graphics, mouseX, mouseY, partialTick);
        renderTooltip(graphics, mouseX, mouseY);
    }
}
