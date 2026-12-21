package cn.zzydd.mcmod.rick_technology.client.screen;

import cn.zzydd.mcmod.rick_technology.Diagnostics;
import cn.zzydd.mcmod.rick_technology.block.entity.AetherCrystalGeneratorBlockEntity;
import cn.zzydd.mcmod.rick_technology.block.entity.EmitterRedstoneMode;
import cn.zzydd.mcmod.rick_technology.menu.SubAetherEmitterMenu;
import cn.zzydd.mcmod.rick_technology.network.ModNetworking;
import cn.zzydd.mcmod.rick_technology.network.SetEmitterRadiusPayload;
import cn.zzydd.mcmod.rick_technology.util.EnergyFormat;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Locale;

public final class SubAetherEmitterScreen extends AbstractContainerScreen<SubAetherEmitterMenu> {
    private static final int TEXT = 0xfff2fbff, MUTED = 0xffc3dbe2, AMBER = 0xffffc580;
    // 只在客户端渲染线程使用。配置上限时耗电可达十位数，分组后仍能放入最小窗口。
    private final java.text.NumberFormat costFormat = java.text.NumberFormat.getIntegerInstance(Locale.ROOT);
    private static final int CURRENT = 122, PREVIEW = 220;
    private static final EnergyReadout SUB = new EnergyReadout(54, 27, 212, 0xff228ba7, 0xff15476d);
    private static final EnergyReadout SUPER = new EnergyReadout(54, 27, 212, 0xff9367cb, 0xff50377d);
    private EditBox radiusInput;
    private GlassControls.Action confirmButton, redstoneButton;
    private EmitterRedstoneMode selectedRedstoneMode;
    private int confirmFeedbackTicks;
    private boolean ready, pending, edited;

    public SubAetherEmitterScreen(SubAetherEmitterMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 280;
        imageHeight = 202;
    }

    private boolean strongField() { return menu.tier().blocksAllPortalGuns(); }
    private int accent() { return strongField() ? 0xffdbbaff : 0xff8feaff; }
    private EnergyReadout meter() { return strongField() ? SUPER : SUB; }
    private static MutableComponent label(String key, Object... values) {
        return Component.translatable("gui.rick_technology.emitter_" + key, values);
    }

    @Override
    protected void init() {
        super.init();
        // 原版调整窗口时会重建控件。保留未提交的输入，首次开窗则等 MenuOpenDataPayload 给出实际档位。
        String draft = radiusInput == null ? "" : radiusInput.getValue();
        if (selectedRedstoneMode == null) selectedRedstoneMode = EmitterRedstoneMode.byId(menu.redstoneMode());
        radiusInput = addRenderableWidget(GlassControls.field(font, leftPos + 186, topPos + 88, 68, 18,
                Component.translatable("gui.rick_technology.shield_radius")));
        radiusInput.setMaxLength(5);
        radiusInput.setFilter(text -> text.matches("[0-9]*"));
        radiusInput.setValue(draft);
        radiusInput.setResponder(text -> changed());
        redstoneButton = addRenderableWidget(GlassControls.button(leftPos + 14, topPos + 170, 158, 20,
                redstoneLabel(selectedRedstoneMode), button -> {
                    selectedRedstoneMode = selectedRedstoneMode.next();
                    button.setMessage(redstoneLabel(selectedRedstoneMode));
                    changed();
                }));
        confirmButton = addRenderableWidget(GlassControls.button(leftPos + 179, topPos + 170, 87, 20,
                Component.empty(), button -> confirm()));
        controls();
    }

    private static Component redstoneLabel(EmitterRedstoneMode mode) {
        return Component.translatable("gui.rick_technology.redstone_control",
                Component.translatable("gui.rick_technology.redstone_" + mode.name().toLowerCase(Locale.ROOT)));
    }

    private void controls() {
        redstoneButton.accent(accent(), false);
        confirmButton.accent(accent(), false);
        redstoneButton.active = ready;
        confirmButton.active = ready && !pending && !radiusInput.getValue().isEmpty();
        String action = pending ? "target_submitted" : confirmFeedbackTicks > 0 ? "submitted" : "confirm";
        confirmButton.setMessage(Component.translatable("gui.rick_technology." + action));
    }

    private void changed() {
        edited = true;
        if (!pending) confirmFeedbackTicks = 0;
        controls();
    }

    private void confirm() {
        if (!confirmButton.active) return;
        ModNetworking.channel().sendToServer(new SetEmitterRadiusPayload(
                menu.pos(), Integer.parseInt(radiusInput.getValue()), selectedRedstoneMode.ordinal()));
        pending = true;
        edited = false;
        confirmFeedbackTicks = 20;
        setFocused(null);
        controls();
    }

    public void acceptServerSettings(int radius, int redstoneMode) {
        // 发送只显示「已提交」。后续回执可校正越界输入，但不能覆盖等待期间新编辑的草稿。
        boolean applied = ready && pending && !edited;
        if (!ready || !edited) {
            radiusInput.setValue(Integer.toString(radius));
            selectedRedstoneMode = EmitterRedstoneMode.byId(redstoneMode);
            redstoneButton.setMessage(redstoneLabel(selectedRedstoneMode));
            setFocused(null);
            edited = false;
        }
        ready = true;
        pending = false;
        confirmFeedbackTicks = applied ? 20 : 0;
        controls();
        Diagnostics.debug("EMITTER_SCREEN tier={} radius={} mode={} glass={} strong={}",
                menu.tier(), radius, redstoneMode, ConsoleAppearance.glass(), ConsoleAppearance.strong());
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (radiusInput.isFocused() && (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER)) {
            confirm();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        radiusInput.tick();
        if (confirmFeedbackTicks > 0 && --confirmFeedbackTicks == 0) {
            pending = false;
            controls();
        }
    }

    @Override
    protected void renderBg(GuiGraphics g, float delta, int mx, int my) {
        int x = leftPos, y = topPos;
        boolean glass = GlassControls.standalone(g, x, y, imageWidth, imageHeight, accent());
        if (glass) {
            GlassControls.surface(g, x + 12, y + 67, 256, 79, 9, 0x8097b9ce, 0xc11c3343, 0xb90b1e29);
            GlassControls.surface(g, x + 174, y + 69, 92, 75, 8, 0x6680a6ba,
                    strongField() ? 0x83543978 : 0x83326780, 0x460c1a2b);
        } else {
            g.fill(x, y, x + imageWidth, y + imageHeight, 0xf0131b22);
            g.fill(x + 3, y + 3, x + imageWidth - 3, y + imageHeight - 3, 0xff24343d);
            g.fill(x + 12, y + 67, x + 268, y + 146, 0xff14222b);
            g.fill(x + 174, y + 69, x + 266, y + 144, strongField() ? 0xff30283f : 0xff1e3848);
        }
        g.fill(x + 12, y + 10, x + 15, y + 20, accent());
        g.fill(x + 19, y + 85, x + 261, y + 86, 0x6689b0bd);
        meter().draw(g, x, y, menu.energy(), menu.tier().capacity(), glass);
    }

    private void status(GuiGraphics g) {
        // 运行标志属于已结算的这一刻。最后一笔已扣空时仍在运行，不能按扣费后的余额反推。
        String key = !ready || menu.energyCost() <= 0 ? "sync" : menu.active() ? "active"
                : menu.energy() < menu.energyCost() ? "empty" : menu.redstoneMode() != 0 ? "paused" : "idle";
        int color = menu.active() ? 0xff91ffbf : "empty".equals(key) ? AMBER : MUTED;
        var text = label(key);
        int width = font.width(text), x = 266 - width;
        if (ConsoleAppearance.glass())
            GlassControls.surface(g, x - 12, 7, width + 18, 16, 8, 0x799abdbf, 0xaa20343c, 0xc015252c);
        g.fill(x - 7, 13, x - 4, 16, color);
        g.drawString(font, text, x, 11, color);
    }

    private int draftRadius() {
        return radiusInput.getValue().isEmpty() ? -1 : Integer.parseInt(radiusInput.getValue());
    }

    private int bounded(int radius) {
        return Mth.clamp(radius, menu.tier().minRadius(), menu.tier().maxRadius());
    }

    private static Component runtime(int energy, int cost) {
        // 发射器按整刻扣费，无外部补电时不足一刻不能继续。以 20 TPS 折算，红石暂停不计入运行时长。
        int ticks = energy / cost;
        return ticks > 0 && ticks < 20 ? label("short") : EnergyReadout.duration(ticks / 20);
    }

    private void readings(GuiGraphics g, int column, int cost) {
        if (cost <= 0) {
            g.drawCenteredString(font, "–", column, 111, MUTED);
            g.drawCenteredString(font, "–", column, 130, MUTED);
            return;
        }
        int color = cost > menu.energy() ? AMBER : TEXT;
        g.drawCenteredString(font, costFormat.format(cost), column, 111, color);
        g.drawCenteredString(font, runtime(menu.energy(), cost), column, 130, color);
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mx, int my) {
        int energy = menu.energy(), capacity = menu.tier().capacity();
        g.drawString(font, title, 20, 11, accent());
        status(g);
        g.drawString(font, Component.translatable("gui.rick_technology.energy"), 14, 31, TEXT);
        g.drawString(font, Component.translatable("gui.rick_technology.energy_value",
                EnergyFormat.compact(energy), EnergyFormat.compact(capacity)), 60, 31, TEXT);
        String amount = EnergyReadout.percent(energy, capacity);
        g.drawString(font, amount, 260 - font.width(amount), 31, TEXT);
        g.drawString(font, label(strongField() ? "blocks_all" : "blocks_basic"), 14, 51, TEXT);
        var interval = label("range", menu.tier().minRadius(), menu.tier().maxRadius());
        g.drawString(font, interval, 266 - font.width(interval), 51, MUTED);

        int draft = draftRadius();
        boolean clamped = draft >= 0 && draft != bounded(draft);
        g.drawString(font, label("setting"), 20, 74, MUTED);
        g.drawCenteredString(font, label("current"), CURRENT, 74, TEXT);
        g.drawCenteredString(font, clamped ? label("limited", bounded(draft)) : label("preview"),
                PREVIEW, 74, clamped ? AMBER : accent());
        g.drawString(font, Component.translatable("gui.rick_technology.shield_radius"), 20, 93, MUTED);
        g.drawCenteredString(font, ready ? Integer.toString(menu.radius()) : "–", CURRENT, 93, TEXT);
        g.drawString(font, label("usage"), 20, 111, MUTED);
        g.drawString(font, label("runtime"), 20, 130, MUTED);
        readings(g, CURRENT, menu.energyCost());
        readings(g, PREVIEW, draft < 0 ? 0 : menu.tier().energyCost(bounded(draft)));

        g.drawString(font, label("reference"), 14, 153, MUTED);
        var reference = EnergyFormat.compact(AetherCrystalGeneratorBlockEntity.outputRate()) + " FE/t";
        g.drawString(font, reference, 266 - font.width(reference), 153, TEXT);
    }

    private void details(GuiGraphics g, int mx, int my) {
        int x = mx - leftPos, y = my - topPos;
        boolean preview = x >= 174 && y >= 67 && y < 146;
        int draft = draftRadius();
        if (redstoneButton.isMouseOver(mx, my)) {
            g.renderComponentTooltip(font, java.util.List.of(label("applied", redstoneLabel(
                    EmitterRedstoneMode.byId(menu.redstoneMode()))), label("cycle").withStyle(ChatFormatting.GRAY)), mx, my);
            return;
        }
        if (!meter().contains(x, y) && !(x >= 12 && x < 268 && y >= 108 && y < 165)) return;
        if (preview && draft < 0) return;
        int radius = preview ? bounded(draft) : menu.radius();
        int cost = preview ? menu.tier().energyCost(radius) : menu.energyCost();
        if (cost <= 0) return;
        var lines = new ArrayList<Component>();
        lines.add(label(preview ? "preview" : "current").append("  ").append(label("radius", radius))
                .withStyle(strongField() ? ChatFormatting.LIGHT_PURPLE : ChatFormatting.AQUA));
        lines.add(Component.literal(String.format(Locale.ROOT, "%,d / %,d FE", menu.energy(), menu.tier().capacity())));
        lines.add(Component.translatable("gui.rick_technology.current_cost", costFormat.format(cost)));
        lines.add(label("reserve", runtime(menu.energy(), cost)));
        if (cost > menu.tier().capacity()) lines.add(label("over").withStyle(ChatFormatting.GOLD));
        lines.add(label("max_output", String.format(Locale.ROOT, "%,d", AetherCrystalGeneratorBlockEntity.outputRate()))
                .withStyle(ChatFormatting.GRAY));
        g.renderComponentTooltip(font, lines, mx, my);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float delta) {
        if (!ConsoleAppearance.glass()) renderBackground(g);
        super.render(g, mx, my, delta);
        renderTooltip(g, mx, my);
        if (ready) details(g, mx, my);
    }
}
