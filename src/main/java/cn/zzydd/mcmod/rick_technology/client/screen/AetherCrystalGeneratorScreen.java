package cn.zzydd.mcmod.rick_technology.client.screen;

import cn.zzydd.mcmod.rick_technology.block.entity.AetherCrystalGeneratorBlockEntity;
import cn.zzydd.mcmod.rick_technology.menu.AetherCrystalGeneratorMenu;
import cn.zzydd.mcmod.rick_technology.util.EnergyFormat;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

public final class AetherCrystalGeneratorScreen extends AbstractContainerScreen<AetherCrystalGeneratorMenu> {
    public AetherCrystalGeneratorScreen(AetherCrystalGeneratorMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 260;
        imageHeight = 202;
        inventoryLabelY = 98;
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        int x = leftPos;
        int y = topPos;
        graphics.fill(x, y, x + imageWidth, y + imageHeight, 0xF0131B22);
        graphics.fill(x + 3, y + 3, x + imageWidth - 3, y + imageHeight - 3, 0xFF24343D);

        graphics.fill(x + 43, y + 28, x + 242, y + 44, 0xFF10191E);
        int energyFill = (int) ((long) 195 * menu.energy() / AetherCrystalGeneratorBlockEntity.capacity());
        graphics.fill(x + 45, y + 30, x + 45 + energyFill, y + 42, 0xFF39DDB8);

        drawSlot(graphics, x + 43, y + 48);
        drawSlot(graphics, x + 223, y + 48);
        graphics.fill(x + 67, y + 53, x + 143, y + 62, 0xFF10191E);
        int fuelFill = (int) (72L * menu.burnRemaining()
                / AetherCrystalGeneratorBlockEntity.maxFuelEnergy());
        graphics.fill(x + 69, y + 55, x + 69 + fuelFill, y + 60, 0xFFB66CFF);

        graphics.fill(x + 14, y + 88, x + 246, y + 90, 0xFF4F7786);
        for (int row = 0; row < 4; row++) {
            int slotY = row < 3 ? y + 108 + row * 18 : y + 166;
            for (int column = 0; column < 9; column++) drawSlot(graphics, x + 48 + column * 18, slotY);
        }
    }

    private static void drawSlot(GuiGraphics graphics, int x, int y) {
        graphics.fill(x, y, x + 18, y + 18, 0xFF0C1317);
        graphics.fill(x + 1, y + 1, x + 17, y + 17, 0xFF71828A);
        graphics.fill(x + 2, y + 2, x + 16, y + 16, 0xFF17242B);
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.drawString(font, title, 12, 9, 0xFFFFFFFF, false);
        graphics.drawString(font, Component.translatable("gui.rick_technology.energy"), 18, 32, 0xFFFFFFFF, true);
        graphics.drawString(font, Component.translatable("gui.rick_technology.energy_value",
                        EnergyFormat.compact(menu.energy()),
                        EnergyFormat.compact(AetherCrystalGeneratorBlockEntity.capacity())),
                47, 32, 0xFFFFFFFF, true);
        graphics.drawString(font, Component.translatable("gui.rick_technology.generator_fuel"), 18, 54, 0xFFFFFFFF, false);
        Component chargeLabel = Component.translatable("gui.rick_technology.generator_charge");
        graphics.drawString(font, chargeLabel, 217 - font.width(chargeLabel), 54, 0xFFFFFFFF, false);
        graphics.drawString(font, Component.translatable("gui.rick_technology.generator_output",
                        EnergyFormat.compact(AetherCrystalGeneratorBlockEntity.outputRate())),
                18, 72, 0xFFFFFFFF, false);
        String stateKey = menu.active() ? "generating" : menu.burnRemaining() > 0 ? "paused" : "idle";
        graphics.drawString(font, Component.translatable("gui.rick_technology.generator_" + stateKey),
                123, 72, 0xFFFFFFFF, false);
        graphics.drawString(font, playerInventoryTitle, 49, inventoryLabelY, 0xFFFFFFFF, false);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics);
        super.render(graphics, mouseX, mouseY, partialTick);
        renderTooltip(graphics, mouseX, mouseY);
    }
}
