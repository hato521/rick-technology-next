package cn.zzydd.mcmod.rick_technology.client.screen;

import cn.zzydd.mcmod.rick_technology.Diagnostics;
import cn.zzydd.mcmod.rick_technology.block.entity.AetherCrystalGeneratorBlockEntity;
import cn.zzydd.mcmod.rick_technology.menu.AetherCrystalGeneratorMenu;
import cn.zzydd.mcmod.rick_technology.util.EnergyFormat;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.player.Inventory;

import java.util.ArrayList;
import java.util.Locale;

public final class AetherCrystalGeneratorScreen extends AbstractContainerScreen<AetherCrystalGeneratorMenu> {
    private static final int CYAN = 0xff86e5ff, MINT = 0xff8bffc3, AMBER = 0xffffc580;
    private static final int TEXT = 0xfff1faff, MUTED = 0xffbdd6db;
    private static final EnergyReadout POWER = new EnergyReadout(50, 27, 196, 0xff279782, 0xff16605e);
    private static final EnergyReadout FUEL = new EnergyReadout(67, 49, 86, 0xff9166c9, 0xff553e85);

    public AetherCrystalGeneratorScreen(AetherCrystalGeneratorMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 260;
        imageHeight = 202;
    }

    @Override
    protected void init() {
        super.init();
        Diagnostics.debug("GENERATOR_SCREEN glass={} strong={}", ConsoleAppearance.glass(), ConsoleAppearance.strong());
    }

    private static MutableComponent label(String key, Object... args) {
        return Component.translatable("gui.rick_technology.generator_" + key, args);
    }

    @Override
    protected void renderBg(GuiGraphics g, float delta, int mx, int my) {
        int x = leftPos, y = topPos;
        boolean glass = GlassControls.standalone(g, x, y, imageWidth, imageHeight, CYAN);
        if (glass) {
            GlassControls.sockets(g, x, y, menu.slots, 2);
        } else {
            g.fill(x, y, x + imageWidth, y + imageHeight, 0xF0131B22);
            g.fill(x + 3, y + 3, x + imageWidth - 3, y + imageHeight - 3, 0xFF24343D);
            for (var slot : menu.slots) {
                int sx = x + slot.x, sy = y + slot.y;
                g.fill(sx - 1, sy - 1, sx + 17, sy + 17, 0xff0c1317);
                g.fill(sx, sy, sx + 16, sy + 16, 0xff71828a);
                g.fill(sx + 1, sy + 1, sx + 15, sy + 15, 0xff17242b);
            }
        }
        g.fill(x + 12, y + 10, x + 15, y + 20, CYAN);
        g.fill(x + 14, y + 88, x + 246, y + 89, 0x886ba1aa);
        POWER.draw(g, x, y, menu.energy(), AetherCrystalGeneratorBlockEntity.capacity(), glass);
        FUEL.draw(g, x, y, menu.burnRemaining(), menu.burnTotal(), glass);
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mx, int my) {
        int power = menu.energy(), max = AetherCrystalGeneratorBlockEntity.capacity();
        int fuel = menu.burnRemaining(), total = menu.burnTotal();
        g.drawString(font, title, 20, 11, TEXT);
        var state = menu.active() ? label("generating") : fuel > 0 ? label("paused")
                : power > 0 ? label("buffered") : label("idle");
        int color = menu.active() ? MINT : fuel > 0 ? CYAN : AMBER;
        int statusX = 246 - font.width(state);
        if (ConsoleAppearance.glass())
            GlassControls.surface(g, statusX - 12, 7, 18 + font.width(state), 16, 8, 0x799abdbf, 0xaa20343c, 0xc015252c);
        g.fill(statusX - 7, 13, statusX - 4, 16, color);
        g.drawString(font, state, statusX, 11, color);

        g.drawString(font, Component.translatable("gui.rick_technology.energy"), 13, 31, TEXT);
        g.drawString(font, Component.translatable("gui.rick_technology.energy_value",
                EnergyFormat.compact(power), EnergyFormat.compact(max)), POWER.x() + 6, 31, TEXT);
        Component amount = power > max ? label("over") : Component.literal(EnergyReadout.percent(power, max));
        g.drawString(font, amount, 240 - font.width(amount), 31, power > max ? AMBER : TEXT);
        g.drawString(font, label("fuel"), 13, 53, TEXT);
        if (fuel > total) {
            g.drawCenteredString(font, label("over"), FUEL.x() + FUEL.width() / 2, 53, AMBER);
        } else {
            g.drawCenteredString(font, EnergyFormat.compact(fuel) + " FE", FUEL.x() + FUEL.width() / 2, 53, TEXT);
        }
        Component charge = label("charge");
        g.drawString(font, charge, 217 - font.width(charge), 53, TEXT);
        g.drawString(font, label("rate", EnergyFormat.compact(AetherCrystalGeneratorBlockEntity.generationRate())), 13, 73, MUTED);
        Component output = label("output", EnergyFormat.compact(AetherCrystalGeneratorBlockEntity.outputRate()));
        g.drawString(font, output, 246 - font.width(output), 73, MUTED);
        g.drawString(font, playerInventoryTitle, 49, 95, MUTED);
    }

    // 只折算已经入仓的燃料。满仓暂停和低负荷都会延长实际时间，不能当作关机倒计时。
    private static Component duration(int fuel, int rate) {
        long perSecond = 20L * Math.max(1, rate);
        long seconds = (fuel + perSecond - 1) / perSecond;
        return EnergyReadout.duration(seconds);
    }

    private void details(GuiGraphics g, int mx, int my, boolean fuel) {
        int value = fuel ? menu.burnRemaining() : menu.energy();
        int limit = fuel ? menu.burnTotal() : AetherCrystalGeneratorBlockEntity.capacity();
        var lines = new ArrayList<Component>();
        var heading = label(fuel ? "fuel_store" : "power_store");
        if (value <= limit) heading.append("  " + EnergyReadout.percent(value, limit));
        lines.add(heading.withStyle(fuel ? ChatFormatting.LIGHT_PURPLE : ChatFormatting.AQUA));
        lines.add(Component.literal(String.format(Locale.ROOT, "%,d / %,d FE", value, limit)));
        if (value > limit) lines.add(label("over_hint").withStyle(ChatFormatting.GOLD));
        if (fuel) {
            int rate = AetherCrystalGeneratorBlockEntity.generationRate();
            lines.add(label("duration", duration(value, rate)));
            lines.add(label("rate", String.format(Locale.ROOT, "%,d", rate)).withStyle(ChatFormatting.GRAY));
        } else {
            lines.add(label("output", String.format(Locale.ROOT, "%,d", AetherCrystalGeneratorBlockEntity.outputRate()))
                    .withStyle(ChatFormatting.GRAY));
        }
        g.renderComponentTooltip(font, lines, mx, my);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float delta) {
        if (!ConsoleAppearance.glass()) renderBackground(g);
        super.render(g, mx, my, delta);
        renderTooltip(g, mx, my);
        if (!menu.getCarried().isEmpty()) return;
        if (POWER.contains(mx - leftPos, my - topPos)) details(g, mx, my, false);
        if (FUEL.contains(mx - leftPos, my - topPos)) details(g, mx, my, true);
    }
}
