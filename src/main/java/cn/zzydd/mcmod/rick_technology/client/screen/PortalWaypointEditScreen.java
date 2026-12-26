package cn.zzydd.mcmod.rick_technology.client.screen;

import cn.zzydd.mcmod.rick_technology.Diagnostics;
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
import java.util.UUID;
import cn.zzydd.mcmod.rick_technology.network.HistoryBookmark;
import cn.zzydd.mcmod.rick_technology.network.WaypointListPayload;
import cn.zzydd.mcmod.rick_technology.network.NotePackets;
import cn.zzydd.mcmod.rick_technology.item.WaypointNoteItem;
import net.minecraft.client.gui.components.Tooltip;

public final class PortalWaypointEditScreen extends Screen {
    private PortalConsole frame;
    private PortalConsole.Columns columns;
    private static final int WIDTH = 260;
    private final PortalWaypointListScreen parent;
    private final InteractionHand hand;
    private final PortalWaypoint original;
    private final boolean creating;
    private final PortalHistoryDetailScreen detail;
    private final UUID history;
    private final boolean destination;
    private Button confirm;
    private Button locateButton;
    private Button imprint;
    private UUID previewing;
    private int pending;
    private Component feedback;
    private EditBox nameInput;
    private EditBox xInput;
    private EditBox yInput;
    private EditBox zInput;
    private final List<ResourceLocation> dimensions = new ArrayList<>();
    private int dimensionIndex;
    private boolean horizontal;
    private int color;
    private Button dimensionButton;
    private Button directionButton;
    private Button colorButton;
    private final SelectorWheel selectorWheel = new SelectorWheel();

    public PortalWaypointEditScreen(PortalWaypointListScreen parent, InteractionHand hand,
                                    PortalWaypoint original, boolean creating) {
        this(parent,hand,original,creating,null,null,false);
    }

    PortalWaypointEditScreen(PortalWaypointListScreen parent, InteractionHand hand, PortalWaypoint original,
                             PortalHistoryDetailScreen detail, UUID history, boolean destination) {
        this(parent,hand,original,true,detail,history,destination);
    }

    private PortalWaypointEditScreen(PortalWaypointListScreen parent, InteractionHand hand, PortalWaypoint original,
                                     boolean creating, PortalHistoryDetailScreen detail, UUID history, boolean destination) {
        super(Component.translatable(creating
                ? "gui.rick_technology.waypoint_create_title"
                : "gui.rick_technology.waypoint_edit_title"));
        this.parent = parent;
        this.hand = hand;
        this.original = original;
        this.creating = creating;
        this.detail = detail;
        this.history = history;
        this.destination = destination;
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
        if (!creating) {
            var label = Component.translatable("gui.rick_technology.locate_here");
            // Keep the button between the name label's left edge and the end of the X field.
            int width = columns.x(30) + columns.span(58) - columns.x(12);
            if (font.width(label) > width - 6) label = Component.translatable("gui.rick_technology.locate_short");
            locateButton = addRenderableWidget(GlassControls.button(columns.x(12), top + 50,
                    width, 17, label, button -> locateHere()));
            locateButton.setTooltip(Tooltip.create(Component.translatable(GearPreferences.autoSave()
                    ? "gui.rick_technology.locate_immediate" : "gui.rick_technology.locate_manual")));
        }
        int coordinateY = top + (creating ? 67 : 69);
        xInput = coordinateBox(columns.x(30), coordinateY, currentX);
        yInput = coordinateBox(columns.x(105), coordinateY, currentY);
        zInput = coordinateBox(columns.x(180), coordinateY, currentZ);

        dimensions.clear();
        if (minecraft != null && minecraft.getConnection() != null) {
            minecraft.getConnection().levels().stream().map(key -> key.location())
                    .sorted(Comparator.comparing(ResourceLocation::toString)).forEach(dimensions::add);
        }
        dimensionButton = addRenderableWidget(GlassControls.button(columns.x(72),top+97,columns.span(174),20,
                Component.empty(),button->cycle(button,1)));
        selectDimension(currentDimension);

        horizontal = currentHorizontal;
        directionButton = addRenderableWidget(GlassControls.button(columns.x(72),top+123,columns.span(174),20,
                directionText(),button->cycle(button,1)));

        color = currentColor;
        colorButton = addRenderableWidget(GlassControls.button(columns.x(72),top+149,columns.span(174),20,
                colorText(),button->cycle(button,1)));

        confirm = addRenderableWidget(GlassControls.button(columns.x(creating ? 42 : 12),top+201,columns.span(creating ? 78 : 72),20,
                Component.translatable("gui.rick_technology.confirm"),button->save()));
        addRenderableWidget(GlassControls.button(columns.x(creating ? 140 : 90),top+201,columns.span(creating ? 78 : 72),20,
                Component.translatable("gui.rick_technology.cancel"),button->cancel()));
        if (!creating) {
            var copy = GlassControls.button(columns.x(174),top+201,columns.span(72),20,
                    WaypointNoteItem.text("imprint"),b -> imprint());
            copy.setTooltip(Tooltip.create(WaypointNoteItem.text("imprint_hint")));
            imprint = addRenderableWidget(copy);
        }
        enableEditing(pending == 0 && previewing == null);
    }

    private void enableEditing(boolean enabled) {
        confirm.active = dimensionButton.active = directionButton.active = colorButton.active = enabled;
        if (locateButton != null) locateButton.active = enabled;
        if (imprint != null) imprint.active = enabled;
        for (var box : List.of(nameInput,xInput,yInput,zInput)) box.setEditable(enabled);
    }

    public void acceptWaypoints(WaypointListPayload payload) {
        if (detail != null) detail.acceptWaypoints(payload);
    }

    public void bookmarkResult(HistoryBookmark.Reply reply) {
        if (detail == null || pending == 0 || reply.sequence()!=pending
                || reply.menu()!=parent.gunScreen().getMenu().containerId) return;
        pending = 0;
        if (reply.result() == HistoryBookmark.Result.SAVED) {
            minecraft.setScreen(detail);
            return;
        }
        enableEditing(true);
        feedback = Component.translatable("gui.rick_technology.history." +
                reply.result().name().toLowerCase(java.util.Locale.ROOT));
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

    private void selectDimension(ResourceLocation id) {
        // A saved or newly entered dimension can be absent from the connection's list.
        if (!dimensions.contains(id)) dimensions.add(id);
        dimensionIndex = dimensions.indexOf(id);
        dimensionButton.setMessage(dimensionText());
    }

    private void locateHere() {
        var player = minecraft.player;
        if (player == null || creating || pending != 0 || previewing != null) return;
        var pos = player.blockPosition();
        selectDimension(player.level().dimension().location());
        xInput.setValue(Integer.toString(pos.getX()));
        yInput.setValue(Integer.toString(pos.getY()));
        zInput.setValue(Integer.toString(pos.getZ()));
        feedback = null;
        // Only update this waypoint. The gun's selected target has its own submission path.
        boolean autoSave = GearPreferences.autoSave();
        Diagnostics.debug("event=WAYPOINT_LOCATE_HERE autoSave={}", autoSave);
        if (autoSave) save();
    }

    private Component dimensionText() {
        var id = dimensions.get(dimensionIndex);
        for (var provider : cn.zzydd.mcmod.rick_technology.client.api.RickTechnologyClientApi.panelDimensions()) {
            var label = provider.label(id);
            if (label != null) return label;
        }
        return Component.translatableWithFallback(id.toLanguageKey("dimension.rick_technology"),id.toString());
    }

    private Component directionText() {
        return Component.translatable(horizontal
                ? "gui.rick_technology.terminal_horizontal"
                : "gui.rick_technology.terminal_vertical");
    }

    private Component colorText() {
        return Component.translatable("gui.rick_technology.waypoint_color_value", color + 1);
    }

    private void imprint() {
        if (creating || previewing != null) return;
        try {
            String name = nameInput.getValue().trim();
            if (name.isBlank()) name = original.name().isBlank() ? parent.defaultName() : original.name();
            if (!WaypointNoteItem.validName(name)) throw new IllegalArgumentException();
            // 借用编辑表单的字段编码，绝不调用保存、拍照或选址。回到编辑页时保留所有草稿。
            var draft = new WaypointMutationPayload(WaypointMutationPayload.Action.UPDATE,hand,original.id(),name,
                    Integer.parseInt(xInput.getValue()),Integer.parseInt(yInput.getValue()),Integer.parseInt(zInput.getValue()),
                    dimensions.get(dimensionIndex),horizontal,color);
            previewing = UUID.randomUUID();
            enableEditing(false);
            feedback = WaypointNoteItem.text("pending");
            ModNetworking.channel().sendToServer(new NotePackets.Draft(parent.gunScreen().getMenu().containerId,previewing,draft));
        } catch (IllegalArgumentException invalid) {
            feedback = WaypointNoteItem.text("invalid");
        }
    }

    boolean takePreview(UUID key, Component refusal) {
        if (!key.equals(previewing)) return false;
        previewing = null;
        feedback = refusal;
        enableEditing(true);
        return true;
    }

    void printed(Component message) {
        parent.noteReceipt(message);
        minecraft.setScreen(parent);
    }

    private void save() {
        if (pending != 0 || previewing != null) return;
        try {
            String name = nameInput.getValue().trim();
            if (name.isEmpty()) throw new IllegalArgumentException();
            int x=Integer.parseInt(xInput.getValue()),y=Integer.parseInt(yInput.getValue()),z=Integer.parseInt(zInput.getValue());
            var dimension=dimensions.get(dimensionIndex);
            var player=minecraft.player;
            boolean moved=x!=original.x() || y!=original.y() || z!=original.z()
                    || !dimension.equals(original.dimension()) || horizontal!=original.horizontal();
            // 从历史另存时，即使这刻站在该端也不能用当前视野覆盖现场图。
            boolean local=moved || creating && detail==null;
            var capture=local && player!=null && x==player.getBlockX() && y==player.getBlockY()
                    && z==player.getBlockZ() && dimension.equals(player.level().dimension().location())
                    ? cn.zzydd.mcmod.rick_technology.client.snapshot.SnapshotClient.stageLocal():null;
            var draft = new WaypointMutationPayload(
                    creating ? WaypointMutationPayload.Action.CREATE : WaypointMutationPayload.Action.UPDATE,
                    hand,original.id(),name,x,y,z,dimension,horizontal,color,capture);
            if (detail == null) {
                ModNetworking.channel().sendToServer(draft);
                minecraft.setScreen(parent);
            } else {
                var menu = parent.gunScreen().getMenu();
                pending = menu.bookmarks.nextSequence();
                feedback = Component.translatable("gui.rick_technology.history.saving");
                enableEditing(false);
                ModNetworking.channel().sendToServer(new HistoryBookmark.Request(
                        menu.containerId,pending,history,destination,draft));
            }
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
        leave(()->minecraft.setScreen(detail == null ? parent : detail));
    }
    private void leave(Runnable next) {
        if (previewing != null) takePreview(previewing,null);
        if (pending != 0 || !changed()) next.run();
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
        int axisY = xInput.getY() + 5;
        graphics.drawString(font, "X", columns.x(18), axisY, 0xFFFFFFFF, false);
        graphics.drawString(font, "Y", columns.x(93), axisY, 0xFFFFFFFF, false);
        graphics.drawString(font, "Z", columns.x(168), axisY, 0xFFFFFFFF, false);
        graphics.drawString(font, Component.translatable("gui.rick_technology.dimension"), columns.x(12), top + 103, 0xFFB9CED7, false);
        graphics.drawString(font, Component.translatable("gui.rick_technology.waypoint_direction"), columns.x(12), top + 129, 0xFFB9CED7, false);
        graphics.fill(columns.x(14), top + 154, columns.x(27), top + 167, WaypointColors.argb(color));
        graphics.drawString(font, Component.translatable("gui.rick_technology.waypoint_color"), columns.x(32), top + 156, 0xFFB9CED7, false);
        var status = feedback == null ? Component.translatable("gui.rick_technology.waypoint_created",
                DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(new Date(original.createdAt()))) : feedback;
        int line = top + (feedback == null ? 179 : 177);
        for (var text : font.split(status,columns.span(236))) {
            graphics.drawString(font,text,columns.x(12),line,feedback!=null && pending==0 && previewing==null ? 0xffff8888 : 0xffb9ced7,false);
            line += font.lineHeight+1;
        }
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
