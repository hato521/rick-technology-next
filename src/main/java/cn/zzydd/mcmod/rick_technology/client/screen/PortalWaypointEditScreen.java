package cn.zzydd.mcmod.rick_technology.client.screen;

import cn.zzydd.mcmod.rick_technology.client.waypoint.WaypointColors;
import cn.zzydd.mcmod.rick_technology.network.WaypointMutationPayload;
import cn.zzydd.mcmod.rick_technology.network.ModNetworking;
import cn.zzydd.mcmod.rick_technology.waypoint.PortalWaypoint;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;

public final class PortalWaypointEditScreen extends Screen {
    private PortalConsole frame;
    private PortalConsole.Columns columns;
    private static final int WIDTH = 260;
    private final PortalWaypointListScreen parent;
    private final InteractionHand hand;
    private final PortalWaypoint original;
    private final boolean creating;
    private EditBox nameInput;
    private EditBox xInput;
    private EditBox yInput;
    private EditBox zInput;
    private List<ResourceLocation> dimensions = List.of();
    private int dimensionIndex;
    private boolean horizontal;
    private int color;
    private Button dimensionButton;
    private Button directionButton;
    private Button colorButton;
    private final SelectorWheel selectorWheel = new SelectorWheel();

    public PortalWaypointEditScreen(PortalWaypointListScreen parent, InteractionHand hand,
                                    PortalWaypoint original, boolean creating) {
        super(Component.translatable(creating
                ? "gui.rick_technology.waypoint_create_title"
                : "gui.rick_technology.waypoint_edit_title"));
        this.parent = parent;
        this.hand = hand;
        this.original = original;
        this.creating = creating;
    }

    @Override
    protected void init() {
        frame=parent.gunScreen().childConsole(this,PortalConsole.mainTab(),this::addRenderableWidget);
        columns=frame.columns(WIDTH);
        frame.beforeNavigation(this::leave);
        String currentName = nameInput == null ? original.name() : nameInput.getValue();
        String currentX = xInput == null ? Integer.toString(original.x()) : xInput.getValue();
        String currentY = yInput == null ? Integer.toString(original.y()) : yInput.getValue();
        String currentZ = zInput == null ? Integer.toString(original.z()) : zInput.getValue();
        ResourceLocation currentDimension = dimensionButton == null ? original.dimension() : dimensions.get(dimensionIndex);
        boolean currentHorizontal = directionButton == null ? original.horizontal() : horizontal;
        int currentColor = colorButton == null ? original.color() : color;
        int top = frame.top;
        nameInput = GlassControls.field(font, columns.x(72), top + 30, columns.span(174), 18, Component.empty());
        nameInput.setMaxLength(PortalWaypoint.MAX_NAME_LENGTH);
        nameInput.setValue(currentName);
        addRenderableWidget(nameInput);
        xInput = coordinateBox(columns.x(30), top + 67, currentX);
        yInput = coordinateBox(columns.x(105), top + 67, currentY);
        zInput = coordinateBox(columns.x(180), top + 67, currentZ);

        ArrayList<ResourceLocation> available = new ArrayList<>();
        if (minecraft != null && minecraft.getConnection() != null) {
            minecraft.getConnection().levels().stream().map(key -> key.location())
                    .sorted(Comparator.comparing(ResourceLocation::toString)).forEach(available::add);
        }
        if (!available.contains(currentDimension)) available.add(currentDimension);
        dimensions = List.copyOf(available);
        dimensionIndex = Math.max(0, dimensions.indexOf(currentDimension));
        dimensionButton = addRenderableWidget(GlassControls.button(columns.x(72),top+97,columns.span(174),20,
                dimensionText(),button->cycle(button,1)));

        horizontal = currentHorizontal;
        directionButton = addRenderableWidget(GlassControls.button(columns.x(72),top+123,columns.span(174),20,
                directionText(),button->cycle(button,1)));

        color = currentColor;
        colorButton = addRenderableWidget(GlassControls.button(columns.x(72),top+149,columns.span(174),20,
                colorText(),button->cycle(button,1)));

        addRenderableWidget(GlassControls.button(columns.x(42),top+201,columns.span(78),20,
                Component.translatable("gui.rick_technology.confirm"),button->save()));
        addRenderableWidget(GlassControls.button(columns.x(140),top+201,columns.span(78),20,
                Component.translatable("gui.rick_technology.cancel"),button->cancel()));
    }

    private void cycle(Button button,int steps) {
        if(button==dimensionButton) {
            dimensionIndex=Math.floorMod(dimensionIndex + steps%dimensions.size(),dimensions.size());
            button.setMessage(dimensionText());
        } else if(button==directionButton) {
            if((steps & 1)!=0)horizontal=!horizontal;
            button.setMessage(directionText());
        } else if(button==colorButton) {
            color=Math.floorMod(color + steps%PortalWaypoint.COLOR_COUNT,PortalWaypoint.COLOR_COUNT);
            button.setMessage(colorText());
        }
    }

    @Override public boolean mouseScrolled(double x,double y,double amount) {
        Button button=null;
        if(colorButton.isMouseOver(x,y))button=colorButton;
        else if(directionButton.isMouseOver(x,y))button=directionButton;
        else if(dimensions.size()>1 && dimensionButton.isMouseOver(x,y))button=dimensionButton;
        int steps=selectorWheel.steps(button,amount);
        if(button==null || !button.active || amount==0)return super.mouseScrolled(x,y,amount);
        if(steps!=0)cycle(button,steps);
        return true;
    }

    private EditBox coordinateBox(int x, int y, String value) {
        EditBox box = GlassControls.field(font, x, y, columns.span(58), 18, Component.empty());
        box.setMaxLength(11);
        box.setFilter(text -> text.isEmpty() || text.equals("-") || text.matches("-?\\d+"));
        box.setValue(value);
        addRenderableWidget(box);
        return box;
    }

    private Component dimensionText() {
        return Component.literal(dimensions.get(dimensionIndex).toString());
    }

    private Component directionText() {
        return Component.translatable(horizontal
                ? "gui.rick_technology.terminal_horizontal"
                : "gui.rick_technology.terminal_vertical");
    }

    private Component colorText() {
        return Component.translatable("gui.rick_technology.waypoint_color_value", color + 1);
    }

    private void save() {
        try {
            String name = nameInput.getValue().trim();
            if (name.isEmpty()) throw new IllegalArgumentException();
            int x=Integer.parseInt(xInput.getValue()),y=Integer.parseInt(yInput.getValue()),z=Integer.parseInt(zInput.getValue());
            var dimension=dimensions.get(dimensionIndex);
            var player=minecraft.player;
            boolean newPlace=creating || x!=original.x() || y!=original.y() || z!=original.z()
                    || !dimension.equals(original.dimension()) || horizontal!=original.horizontal();
            var capture=newPlace && player!=null && x==player.getBlockX() && y==player.getBlockY()
                    && z==player.getBlockZ() && dimension.equals(player.level().dimension().location())
                    ? cn.zzydd.mcmod.rick_technology.client.snapshot.SnapshotClient.stageLocal():null;
            ModNetworking.channel().sendToServer(new WaypointMutationPayload(
                    creating ? WaypointMutationPayload.Action.CREATE : WaypointMutationPayload.Action.UPDATE,
                    hand,original.id(),name,x,y,z,dimension,horizontal,color,capture));
            minecraft.setScreen(parent);
        } catch (IllegalArgumentException ignored) {
            if (minecraft != null && minecraft.player != null) minecraft.player.displayClientMessage(
                    Component.translatable("message.rick_technology.invalid_waypoint"), true);
        }
    }

    private boolean changed() {
        try {
            return !nameInput.getValue().trim().equals(original.name())
                    || Integer.parseInt(xInput.getValue()) != original.x()
                    || Integer.parseInt(yInput.getValue()) != original.y()
                    || Integer.parseInt(zInput.getValue()) != original.z()
                    || !dimensions.get(dimensionIndex).equals(original.dimension())
                    || horizontal != original.horizontal() || color != original.color();
        } catch (NumberFormatException ignored) {
            return true;
        }
    }

    private void cancel() {
        leave(()->minecraft.setScreen(parent));
    }
    private void leave(Runnable next) {
        if (!changed()) next.run();
        else minecraft.setScreen(new ClearConfirmScreen(confirmed -> {if(confirmed)next.run();else minecraft.setScreen(this);},
                Component.translatable("gui.rick_technology.waypoint_discard_title"),
                Component.translatable("gui.rick_technology.waypoint_discard_prompt")));
    }

    @Override
    public void onClose() { cancel(); }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        PortalConsole.backdrop(graphics);
        int top = frame.top;
        frame.draw(graphics,font,title);
        graphics.drawString(font, Component.translatable("gui.rick_technology.waypoint_name"), columns.x(12), top + 35, 0xFFB9CED7, false);
        graphics.drawString(font, "X", columns.x(18), top + 72, 0xFFFFFFFF, false);
        graphics.drawString(font, "Y", columns.x(93), top + 72, 0xFFFFFFFF, false);
        graphics.drawString(font, "Z", columns.x(168), top + 72, 0xFFFFFFFF, false);
        graphics.drawString(font, Component.translatable("gui.rick_technology.dimension"), columns.x(12), top + 103, 0xFFB9CED7, false);
        graphics.drawString(font, Component.translatable("gui.rick_technology.waypoint_direction"), columns.x(12), top + 129, 0xFFB9CED7, false);
        graphics.fill(columns.x(14), top + 154, columns.x(27), top + 167, WaypointColors.argb(color));
        graphics.drawString(font, Component.translatable("gui.rick_technology.waypoint_color"), columns.x(32), top + 156, 0xFFB9CED7, false);
        graphics.drawString(font, Component.translatable("gui.rick_technology.waypoint_created",
                DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(new Date(original.createdAt()))),
                columns.x(12), top + 179, 0xFFB9CED7, false);
        super.render(graphics, mouseX, mouseY, partialTick);
        frame.dashboard.tooltip(graphics,font,mouseX,mouseY);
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
}
