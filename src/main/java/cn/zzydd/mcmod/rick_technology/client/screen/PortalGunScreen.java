package cn.zzydd.mcmod.rick_technology.client.screen;

import cn.zzydd.mcmod.rick_technology.client.ClientGameEvents;
import cn.zzydd.mcmod.rick_technology.client.api.RickTechnologyClientApi;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import cn.zzydd.mcmod.rick_technology.menu.PortalGunMenu;
import cn.zzydd.mcmod.rick_technology.network.SetPortalTargetPayload;
import cn.zzydd.mcmod.rick_technology.network.RandomPortalTargetRequestPayload;
import cn.zzydd.mcmod.rick_technology.network.RandomPortalTargetPayload;
import cn.zzydd.mcmod.rick_technology.network.ModNetworking;
import cn.zzydd.mcmod.rick_technology.history.PortalHistoryEntry;
import cn.zzydd.mcmod.rick_technology.util.EnergyFormat;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class PortalGunScreen extends AbstractContainerScreen<PortalGunMenu> {
    private EditBox xInput;
    private EditBox yInput;
    private EditBox zInput;
    private Button dimensionButton;
    private Button terminalDirectionButton;
    private final SelectorWheel selectorWheel=new SelectorWheel();
    private EditBox sourcePortalDistanceInput;
    private Button confirmButton;
    private Button randomButton;
    private record LocationAction(Button button, Tooltip manual, Tooltip immediate) {
        // Saving gear preferences does not rebuild the panel. Preserve the hover timer
        // unless the effective preference has actually changed.
        void hint(boolean autoSave) {
            Tooltip tooltip = autoSave ? immediate : manual;
            if (button.getTooltip() != tooltip) button.setTooltip(tooltip);
        }
    }
    private final List<LocationAction> locations = new ArrayList<>();
    private boolean randomPending;
    private Component randomError;
    private long randomErrorUntil;
    private int confirmFeedbackTicks;
    private List<ResourceLocation> dimensions = List.of();
    private List<ResourceLocation> nativeDimensions = List.of();
    private Map<ResourceLocation, ResourceLocation> dimensionDisplayIds = Map.of();
    private int dimensionIndex;
    private boolean terminalHorizontal;
    private PortalGunData.Target draftTarget;
    private Integer draftSourcePortalDistance;
    private PortalGunData.Target lastSubmitted;
    private static int sequence;
    private static java.lang.ref.WeakReference<PortalGunScreen> latestScreen=new java.lang.ref.WeakReference<>(null);
    private int lastSequence;
    private int lastDistance;
    private final int[] legal=new int[4];
    private long editTime=-1;
    private boolean initializing;
    // A deliberate edit can end at the same XYZ as a saved point. Range alone does not change that point.
    private boolean addressEdited;

    private PortalConsole console;
    public interface SidebarControls {
        void attach(PortalConsole frame, java.util.function.Consumer<net.minecraft.client.gui.components.AbstractWidget> add);
    }
    private final List<SidebarControls> sidebarControls=new ArrayList<>();
    private final List<Button> targetActions = new ArrayList<>();
    private final List<java.util.function.Supplier<PanelStatus>> statusRows = new ArrayList<>();
    private final List<Button> dimensionActions = new ArrayList<>();
    private final List<java.util.function.BooleanSupplier> dimensionActionVisibility = new ArrayList<>();
    private boolean externalDimensions;

    /** Empty labels suppress a row. Fraction is clamped to [0,1], or negative for a text-only row. */
    public record PanelStatus(Component text, float fraction, int color) {}
    public void addStatus(java.util.function.Supplier<PanelStatus> status) { statusRows.add(status); }
    public Button addNavigation(Component text, Runnable action) {
        return addNavigation(0,text,action);
    }
    public Button addNavigation(int priority,Component text,Runnable action) {
        return console.addTab(this::addRenderableWidget,text,false,navigation(action),priority);
    }
    public Button addNavigation(Component text,PortalConsole.TabIcon icon,Runnable action){
        return addNavigation(0,text,icon,action);
    }
    public Button addNavigation(int priority,Component text,PortalConsole.TabIcon icon,Runnable action){
        return console.addTab(this::addRenderableWidget,text,false,navigation(action),priority,icon);
    }
    private Runnable navigation(Runnable action) {
        return ()->{
            ResourceLocation previous=selectedDimension();
            action.run();
            // In-place navigation can also edit the dimension displayed by the current panel.
            if(minecraft.screen==this && !previous.equals(selectedDimension()))edited();
        };
    }
    public PortalConsole console() { return console; }
    public void addSidebarControls(SidebarControls controls) {
        sidebarControls.add(controls);
        controls.attach(console,this::addRenderableWidget);
    }
    public PortalConsole childConsole(net.minecraft.client.gui.screens.Screen page,Component selected,
            java.util.function.Consumer<net.minecraft.client.gui.components.AbstractWidget> add) {
        ConsoleViewport.fit(page);
        return childConsole(page.width,page.height,selected,add);
    }
    public PortalConsole childConsole(int width,int height,Component selected,
            java.util.function.Consumer<net.minecraft.client.gui.components.AbstractWidget> add) {
        var frame=new PortalConsole(width,height,hand(),menu.tier(),menu::fluid,menu::energy);
        frame.install(add);
        frame.copyTabsFrom(console,add,selected);
        for(var controls:sidebarControls)controls.attach(frame,add);
        return frame;
    }
    public Button addTargetAction(Component text, Runnable action) {
        Button b = addRenderableWidget(GlassControls.button(0, 0, 54, 20, text, ignored -> action.run()));
        targetActions.add(b);
        int width = contentWidth(), count = targetActions.size();
        for (int i=0;i<count;i++) {
            Button item=targetActions.get(i);
            item.setPosition(contentX()+i*width/count,topPos+180+locateSpace());
            item.setWidth((i+1)*width/count-i*width/count-2);
        }
        return b;
    }
    private int contentX() { return console.bodyX + 6 + console.contentOffset(); }
    private int contentWidth() { return console.bodyWidth-12; }
    // At the minimum GUI size keep room for the extension status immediately below the action row.
    private int locateSpace() { return Mth.clamp(imageHeight-217,15,21); }
    /** Register a fixed address during panel initialization. The extension supplies the destination
     * and both hints. The panel applies the same draft and confirmation rules as "use current location". */
    public void addLocationAction(Component text, ResourceLocation dimension, BlockPos position,
                                  Tooltip manual, Tooltip immediate) {
        BlockPos fixed = position.immutable();
        locationButton(text, () -> locate(dimension, fixed), manual, immediate);
    }

    private void locationButton(Component text, Runnable action, Tooltip manual, Tooltip immediate) {
        Button button = addRenderableWidget(GlassControls.button(0, 0, 1, 17, text, b -> action.run()));
        var location = new LocationAction(button, manual, immediate);
        location.hint(GearPreferences.autoSave());
        locations.add(location);
    }

    // Group known locations on the left. The randomizer stays aligned to the right edge of Z.
    private void arrangeLocations() {
        int x = contentX(), y = topPos + 76, width = zInput.getX() + zInput.getWidth() - x;
        int randomWidth = Math.min(font.width(randomButton.getMessage()) + 12, width / 2);
        int space = width - randomWidth - 6 - 4 * (locations.size() - 1);
        Button here = locations.get(0).button();
        int required = locations.stream().mapToInt(l -> Math.max(42, font.width(l.button().getMessage()) + 12)).sum();
        if (required > space) {
            here.setMessage(Component.translatable("gui.rick_technology.locate_short"));
        }
        int remaining = locations.size();
        for (var location : locations) {
            Button b = location.button();
            int desired = Math.max(42, font.width(b.getMessage()) + 12);
            int reserved = Math.min(42, space / remaining) * (remaining - 1);
            int used = Math.min(desired, space - reserved);
            b.setPosition(x, y);
            b.setWidth(used);
            x += used + 4;
            space -= used;
            remaining--;
        }
        randomButton.setPosition(contentX() + width - randomWidth, y);
        randomButton.setWidth(randomWidth);
    }

    public Button addDimensionAction(Component text, java.util.function.BooleanSupplier visible, Runnable action) {
        Button button = addRenderableWidget(GlassControls.button(0, 0, 43, 20, text, ignored -> action.run()));
        dimensionActions.add(button);
        dimensionActionVisibility.add(visible);
        return button;
    }
    private void arrangeDimensionActions() {
        int count = 0;
        for (int i = 0; i < dimensionActions.size(); i++) {
            var action = dimensionActions.get(i);
            action.visible = !externalDimensions && dimensionActionVisibility.get(i).getAsBoolean();
            if (action.visible) count++;
        }
        if (externalDimensions || dimensionActions.isEmpty()) return;
        int w = contentWidth() / (count + 2);
        dimensionButton.setWidth(contentWidth() - count * w);
        int x = dimensionButton.getX() + dimensionButton.getWidth();
        for (var action : dimensionActions) if (action.visible) {
            action.setPosition(x + 2, dimensionButton.getY());
            action.setWidth(w - 2);
            x += w;
        }
    }
    public PortalGunData.Target draftTarget() { return draftTarget; }
    public Integer draftDistance() { return draftSourcePortalDistance; }
    public void draftDistance(Integer value) { draftSourcePortalDistance = value; }
    public void draftTarget(PortalGunData.Target value) { draftTarget = value; }
    /** Use for a player's choice in a child picker, before returning to this panel.
     * Restoring a draft or hydrating display data must not commit a destination. */
    public void selectDraftTarget(PortalGunData.Target target) {
        draftTarget = target;
        addressEdited = true;
        if (GearPreferences.autoSave()) {
            int distance = draftSourcePortalDistance == null ? menu.initialSourcePortalDistance() : draftSourcePortalDistance;
            submit(target, distance, true);
        }
    }
    public InteractionHand hand() { return menu.hand(); }

    public PortalGunScreen(PortalGunMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);

    }

    @Override
    protected void init() {
        initializing=true;
        console = PortalConsole.open(this,hand(),menu.tier(),menu::fluid,menu::energy);
        imageWidth=console.width; imageHeight=console.height;
        super.init();
        targetActions.clear();
        sidebarControls.clear();
        statusRows.clear();
        dimensionActions.clear();
        dimensionActionVisibility.clear();
        externalDimensions = false;
        console.install(this::addRenderableWidget);
        console.beforeNavigation(action->{captureDraft();action.run();});
        console.addTab(this::addRenderableWidget,PortalConsole.mainTab(),true,() -> {
            if(minecraft.screen != this) minecraft.setScreen(this);
        });
        PortalGunData.Target target = draftTarget != null ? draftTarget : menu.initialTarget();
        if(lastSubmitted==null){lastSubmitted=menu.initialTarget();lastDistance=menu.initialSourcePortalDistance();}
        legal[0]=target.x();legal[1]=target.y();legal[2]=target.z();
        legal[3]=draftSourcePortalDistance==null?menu.initialSourcePortalDistance():draftSourcePortalDistance;
        int rowY = topPos + 54;
        int column = contentWidth()/3;
        xInput = coordinateBox(contentX(), rowY, target.x());
        yInput = coordinateBox(contentX()+column, rowY, target.y());
        zInput = coordinateBox(contentX()+2*column, rowY, target.z());
        locations.clear();
        locationButton(Component.translatable("gui.rick_technology.locate_here"), this::locateHere,
                Tooltip.create(Component.translatable("gui.rick_technology.locate_manual")),
                Tooltip.create(Component.translatable("gui.rick_technology.locate_immediate")));

        if (minecraft != null && minecraft.getConnection() != null) {
            dimensions = new ArrayList<>(minecraft.getConnection().levels().stream()
                    .map(key -> key.location()).sorted(Comparator.comparing(ResourceLocation::toString)).toList());
        }
        if (dimensions.isEmpty()) dimensions = new ArrayList<>(List.of(target.dimension()));
        else if (!dimensions.contains(target.dimension())) {
            ArrayList<ResourceLocation> expanded = new ArrayList<>(dimensions);
            expanded.add(target.dimension());
            dimensions = expanded;
        }
        var nativeIds = new java.util.LinkedHashSet<>(dimensions);
        for (var provider : RickTechnologyClientApi.panelDimensions()) nativeIds.addAll(provider.additional(this));
        nativeIds.removeIf(id -> !RickTechnologyClientApi.displayDimension(id).equals(id)
                || RickTechnologyClientApi.panelDimensions().stream().anyMatch(provider -> !provider.list(id)));
        if (nativeIds.isEmpty()) nativeIds.add(net.minecraft.world.level.Level.OVERWORLD.location());
        nativeDimensions = List.copyOf(nativeIds);
        var initial = new ArrayList<>(nativeDimensions);
        if (!initial.contains(target.dimension()) && RickTechnologyClientApi.panelDimensions().stream().allMatch(provider -> provider.confirm(target.dimension())))
            initial.add(target.dimension());
        dimensions = initial;
        dimensionIndex = Math.max(0, dimensions.indexOf(target.dimension()));
        int lower = topPos + locateSpace();
        dimensionButton = addRenderableWidget(GlassControls.button(contentX(), lower + 94, contentWidth(), 20,
                dimensionName(), button -> cycleDimension()));
        dimensionButton.active = menu.tier().crossDimensional();


        terminalHorizontal = target.horizontal();
        sourcePortalDistanceInput = GlassControls.field(font, contentX(), lower + 136, 40, 18,
                Component.translatable("gui.rick_technology.source_portal_distance"));
        sourcePortalDistanceInput.setMaxLength(3);
        sourcePortalDistanceInput.setFilter(text -> text.isEmpty() || text.matches("\\d+"));
        sourcePortalDistanceInput.setValue(Integer.toString(draftSourcePortalDistance != null
                ? draftSourcePortalDistance : menu.initialSourcePortalDistance()));
        addRenderableWidget(sourcePortalDistanceInput);
        terminalDirectionButton = addRenderableWidget(GlassControls.button(contentX()+contentWidth()/3, lower + 135,
                contentWidth()*2/3, 20, terminalDirectionName(), button -> {
                    terminalHorizontal = !terminalHorizontal;
                    button.setMessage(terminalDirectionName());
                    edited();
                }));

        Component randomLabel = Component.translatable("gui.rick_technology.random_hint",
                ClientGameEvents.RANDOM_PORTAL_TARGET.getTranslatedKeyMessage());
        randomButton=addRenderableWidget(GlassControls.button(0, 0, 1, 17, randomLabel, button -> randomTarget()));
        confirmButton = addTargetAction(Component.translatable("gui.rick_technology.confirm"),this::confirm);
        addTargetAction(Component.translatable("gui.rick_technology.waypoints"),this::openWaypoints);
        RickTechnologyClientApi.portalGunScreenExtension().initialize(this);
        arrangeLocations();
        arrangeDimensionActions();
        EditBox[] fields={xInput,yInput,zInput,sourcePortalDistanceInput};
        for(int i=0;i<fields.length;i++){
            final int index=i;fields[i].setResponder(value->{remember(index,value);edited(index!=3);});
        }
        GearOverlay.install(this,console,()->RickTechnologyClientApi.gunSettings(this, BaseGearForm.create(menu.tier())));
        initializing=false;
    }

    private EditBox coordinateBox(int x, int y, int value) {
        EditBox box = GlassControls.field(font, x, y, contentWidth()/3-5, 18, Component.empty());
        box.setMaxLength(11);
        box.setFilter(text -> text.isEmpty() || text.equals("-") || text.matches("-?\\d+"));
        box.setValue(Integer.toString(value));
        addRenderableWidget(box);
        return box;
    }

    private Component dimensionName() {
        ResourceLocation id = dimensions.get(Mth.clamp(dimensionIndex, 0, dimensions.size() - 1));
        for (var provider : RickTechnologyClientApi.panelDimensions()) {
            var label = provider.label(id);
            if (label != null) return label;
        }
        ResourceLocation displayId = RickTechnologyClientApi.displayDimension(
                dimensionDisplayIds.getOrDefault(id, id));
        String translationKey = "dimension.rick_technology." + displayId.getNamespace() + "."
                + displayId.getPath().replace('/', '.');
        return Component.translatable("gui.rick_technology.dimension_value",
                Component.translatableWithFallback(translationKey, displayId.toString()));
    }

    private void cycleDimension() {
        cycleDimension(1);
    }

    private void cycleDimension(int direction) {
        ResourceLocation current = selectedDimension();
        if (!externalDimensions) dimensions = nativeDimensions;
        int index = dimensions.indexOf(current);
        dimensionIndex = Math.floorMod((index<0 && direction<0?0:index)+direction%dimensions.size(), dimensions.size());
        dimensionButton.setMessage(dimensionName());
        edited();
    }

    @Override
    public boolean mouseScrolled(double x, double y, double amount) {
        Button field=dimensionButton.isMouseOver(x,y)?dimensionButton:
                terminalDirectionButton.isMouseOver(x,y)?terminalDirectionButton:null;
        int steps=selectorWheel.steps(field,amount);
        if(field==null || !field.active || amount==0)return super.mouseScrolled(x,y,amount);
        if(field==dimensionButton && steps!=0)cycleDimension(steps);
        else if(field==terminalDirectionButton && (steps & 1)!=0)terminalDirectionButton.onPress();
        return true;
    }

    public void refreshDimensionName() {
        if (dimensionButton != null) dimensionButton.setMessage(dimensionName());
    }

    private Component terminalDirectionName() {
        return Component.translatable(terminalHorizontal
                ? "gui.rick_technology.terminal_horizontal"
                : "gui.rick_technology.terminal_vertical");
    }

    private void locateHere() {
        if(minecraft.player==null)return;
        var player=minecraft.player;
        locate(player.level().dimension().location(), player.blockPosition());
    }

    private void locate(ResourceLocation dimension, BlockPos pos) {
        var here=new PortalGunData.Target(pos.getX(),pos.getY(),pos.getZ(),dimension,terminalHorizontal);
        boolean saveNow = GearPreferences.autoSave();
        if (saveNow) {
            // A deliberate click still supersedes prior intent even at the same address.
            if (!submit(here, legal[3], false, null, false)) return;
        } else {
            if (!selectable(here)) return;
            // Only the panel draft changes. Retire an older edit timer and random reply
            // without cancelling a server request or inheriting a same-address waypoint.
            editTime = -1;
            randomPending = false;
            addressEdited = true;
            resetConfirmation();
        }
        clearRandomError();
        draftTarget=here;
        draftSourcePortalDistance=legal[3];
        legal[0]=here.x();legal[1]=here.y();legal[2]=here.z();
        if(!here.dimension().equals(selectedDimension())){
            // BTC binds the active save and its dimension catalogue when the panel is built.
            rebuildWidgets();
        }else collect(true);
        if (saveNow) submitted();
        else setFocused(null);
    }

    private void confirm() {
        collect(true);
        if(!submit(draftTarget,legal[3],false))return;
        submitted();
    }

    private void submitted(){
        setFocused(null);
        // Transmission alone does not mean the server accepted this address. Only the
        // server sends the saved message, including when an extension redirects a target.
        confirmButton.setMessage(Component.translatable("gui.rick_technology.target_submitted"));
        confirmFeedbackTicks=20;
    }

    private void resetConfirmation(){
        confirmFeedbackTicks=0;
        confirmButton.setMessage(Component.translatable("gui.rick_technology.confirm"));
    }

    private void openWaypoints() {
        if (!captureDraft()) return;
        minecraft.setScreen(new PortalWaypointListScreen(this, menu.hand(), menu.tier(), terminalHorizontal));
    }

    public boolean captureDraft() {
        collect(true);
        if(editTime>=0 && GearPreferences.autoSave())submit(draftTarget,legal[3],true);
        return true;
    }

    private void edited(){edited(true);}
    private void edited(boolean address){
        if(initializing)return;
        addressEdited |= address;
        editTime=net.minecraft.Util.getMillis();
    }
    private void remember(int i,String text){
        try{
            int n=Integer.parseInt(text);
            if(i==1 && minecraft.level!=null && (n<minecraft.level.getMinBuildHeight()-64||n>minecraft.level.getMaxBuildHeight()))return;
            legal[i]=i==3?Mth.clamp(n,PortalGunData.minSourcePortalDistance(),PortalGunData.maxSourcePortalDistance()):n;
        }catch(NumberFormatException ignored){ /* Incomplete minus signs and overflow retain this axis's last valid value. */ }
    }
    private void collect(boolean finish){
        if(xInput==null)return;
        if(finish){
            initializing=true;
            EditBox[] boxes={xInput,yInput,zInput,sourcePortalDistanceInput};
            for(int i=0;i<boxes.length;i++)normalize(boxes[i],i);
            initializing=false;
        }
        draftSourcePortalDistance=legal[3];
        draftTarget=new PortalGunData.Target(legal[0],legal[1],legal[2],selectedDimension(),terminalHorizontal);
    }
    private void normalize(EditBox box,int index){
        var value=Integer.toString(legal[index]);
        if(!box.getValue().equals(value))box.setValue(value);
    }
    private boolean submit(PortalGunData.Target target,int distance,boolean automatic){
        return submit(target,distance,automatic,null,!addressEdited);
    }
    private boolean selectable(PortalGunData.Target target){
        return target != null && RickTechnologyClientApi.panelDimensions().stream().allMatch(p -> p.confirm(target.dimension()));
    }
    private boolean submit(PortalGunData.Target target,int distance,boolean automatic,UUID waypoint,boolean keepWaypoint){
        if(!selectable(target))return false;
        editTime=-1;
        // Packets on the same connection are ordered. Compare against the newest in-flight value as well.
        if(automatic && keepWaypoint && target.equals(lastSubmitted) && distance==lastDistance)return true;
        lastSequence=++sequence;
        latestScreen=new java.lang.ref.WeakReference<>(this);
        ModNetworking.channel().sendToServer(new SetPortalTargetPayload(menu.hand(),target.x(),target.y(),target.z(),
                target.dimension(),target.horizontal(),distance,menu.containerId,automatic,lastSequence,waypoint,keepWaypoint));
        addressEdited=false;
        if(!automatic)randomPending=false;
        lastSubmitted=target;lastDistance=distance;
        return true;
    }
    public static void acknowledge(cn.zzydd.mcmod.rick_technology.network.GearPackets.TargetAck ack){
        var screen=latestScreen.get();
        if(screen==null || screen.menu.containerId!=ack.menu() || screen.lastSequence!=ack.sequence())return;
        // A rejected value can be retried after a deliberate edit. Never write a reply into the editor.
        if(screen.confirmFeedbackTicks>0 && (!ack.target().equals(screen.lastSubmitted) || ack.distance()!=screen.lastDistance))
            screen.resetConfirmation();
        screen.lastSubmitted=ack.target();screen.lastDistance=ack.distance();
    }
    /** An explicit history/waypoint/extension destination is a user selection even with autosave disabled. */
    public void useTarget(PortalGunData.Target target){
        useTarget(target,null);
    }
    private void useTarget(PortalGunData.Target target,UUID waypoint){
        draftTarget=target;
        submit(target,draftSourcePortalDistance==null?menu.initialSourcePortalDistance():draftSourcePortalDistance,false,waypoint,false);
    }
    @Override public void onClose(){captureDraft();super.onClose();}
    @Override public void removed(){if(!initializing && xInput!=null && editTime>=0)captureDraft();super.removed();}
    @Override public void setFocused(net.minecraft.client.gui.components.events.GuiEventListener next){
        var previous=getFocused();super.setFocused(next);
        if(previous==null||previous==next||initializing)return;
        var boxes=new EditBox[]{xInput,yInput,zInput,sourcePortalDistanceInput};
        for(int i=0;i<boxes.length;i++)if(previous==boxes[i]){
            initializing=true;normalize(boxes[i],i);initializing=false;break;
        }
    }

    public void applyWaypoint(cn.zzydd.mcmod.rick_technology.waypoint.PortalWaypoint waypoint) {
        useTarget(new PortalGunData.Target(waypoint.x(), waypoint.y(), waypoint.z(),
                waypoint.dimension(), waypoint.horizontal()),waypoint.id());
    }

    public void applyHistoryEndpoint(PortalHistoryEntry.Endpoint endpoint) {
        useTarget(new PortalGunData.Target(endpoint.x(), endpoint.y(), endpoint.z(),
                endpoint.dimension(), endpoint.horizontal()));
    }

    public void acceptRandomTarget(RandomPortalTargetPayload response) {
        if (!randomPending || !selectedDimension().equals(response.dimension())) return;
        switch(response.result()) {
            case SELECTED -> acceptRandomTarget(response.dimension(),response.x(),response.y(),response.z());
            case DIMENSION -> showRandomError("dimension");
            case EMPTY -> showRandomError("empty");
        }
    }

    private void showRandomError(String key) {
        randomError=Component.translatable("gui.rick_technology.random_target_"+key);
        randomErrorUntil=net.minecraft.Util.getMillis()+5000;
        randomButton.setTooltip(net.minecraft.client.gui.components.Tooltip.create(
                Component.translatable("message.rick_technology.random_target_"+key)));
    }

    private void clearRandomError() {
        if(randomError==null)return;
        randomError=null;
        randomButton.setTooltip(null);
    }

    public void acceptRandomTarget(ResourceLocation dimension, int x, int y, int z) {
        clearRandomError();
        int index = dimensions.indexOf(dimension);
        if (index < 0) return;
        dimensionIndex = index;
        xInput.setValue(Integer.toString(x));
        yInput.setValue(Integer.toString(y));
        zInput.setValue(Integer.toString(z));
        dimensionButton.setMessage(dimensionName());
    }

    public PortalGunTier portalGunTier() {
        return menu.tier();
    }

    public int screenLeft() {
        return leftPos;
    }

    public int screenTop() {
        return topPos;
    }

    public <T extends net.minecraft.client.gui.components.AbstractWidget> T addExtensionWidget(T widget) {
        return addRenderableWidget(widget);
    }

    public void setDimensionButtonBounds(int x, int y, int width, int height) {
        dimensionButton.setX(x);
        dimensionButton.setY(y);
        dimensionButton.setWidth(width);
        dimensionButton.setHeight(height);
    }

    public ResourceLocation selectedDimension() {
        return dimensions.get(dimensionIndex);
    }

    public void selectExtensionDimension(ResourceLocation dimension) {
        int index = dimensions.indexOf(dimension);
        if (index < 0) {
            ArrayList<ResourceLocation> expanded = new ArrayList<>(dimensions);
            expanded.add(dimension);
            dimensions = expanded;
            index = expanded.size() - 1;
        }
        dimensionIndex = index;
        dimensionButton.setMessage(dimensionName());
    }

    public void setExtensionDimensions(Map<ResourceLocation, ResourceLocation> extensionDimensions,
                                       ResourceLocation selectedDimension) {
        if (extensionDimensions.isEmpty()) return;
        externalDimensions = true;
        dimensions = List.copyOf(extensionDimensions.keySet());
        dimensionDisplayIds = Map.copyOf(extensionDimensions);
        dimensionIndex = Math.max(0, dimensions.indexOf(selectedDimension));
        dimensionButton.setMessage(dimensionName());
    }

    public void restoreNativeDimensions() {
        // A catalogue reply can arrive after another extension set a draft on the native page.
        if (!externalDimensions || nativeDimensions.isEmpty()) return;
        ResourceLocation previous = selectedDimension();
        externalDimensions = false;
        dimensions = nativeDimensions;
        dimensionDisplayIds = Map.of();
        dimensionIndex = Math.max(0, dimensions.indexOf(previous));
        dimensionButton.setMessage(dimensionName());
    }

    private void randomTarget() {
        clearRandomError();
        randomPending=true;
        ModNetworking.channel().sendToServer(new RandomPortalTargetRequestPayload(menu.hand(), dimensions.get(dimensionIndex)));
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (ClientGameEvents.CONFIRM_PORTAL_TARGET.matches(keyCode, scanCode)
                && confirmFeedbackTicks == 0) {
            confirm();
            return true;
        }
        if (ClientGameEvents.RANDOM_PORTAL_TARGET.matches(keyCode, scanCode)) {
            randomTarget();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        if(randomError!=null&&net.minecraft.Util.getMillis()>=randomErrorUntil)clearRandomError();
        boolean autoSave = GearPreferences.autoSave();
        for (var location : locations) location.hint(autoSave);
        if(editTime>=0 && autoSave && net.minecraft.Util.getMillis()-editTime>=450){
            collect(false);submit(draftTarget,legal[3],true);
        }
        arrangeDimensionActions();
        if (confirmFeedbackTicks > 0 && --confirmFeedbackTicks == 0) resetConfirmation();
    }

    private void fieldLabel(GuiGraphics graphics, String key, int x, int y) {
        Component label = Component.translatable(key);
        if (ConsoleAppearance.glass()) {
            // The classic translations include a grey colour code that overrides the font colour on bright sky.
            graphics.drawString(font, net.minecraft.ChatFormatting.stripFormatting(label.getString()), x, y, 0xffe1eff8, true);
        } else graphics.drawString(font, label, x, y, PortalConsole.MUTED, false);
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        console.draw(graphics,font,title);
        int x=contentX(), w=contentWidth();
        boolean glass = ConsoleAppearance.glass();
        for(int i=0;i<3;i++)graphics.drawString(font,String.valueOf("XYZ".charAt(i)),x+i*(w/3),topPos+42,
                glass ? 0xffe1eff8 : PortalConsole.MUTED,glass);
        int lower=topPos+locateSpace();
        fieldLabel(graphics,"gui.rick_technology.dimension",x,lower+82);
        if (x+46+font.width(Component.translatable("gui.rick_technology.blocks")) <= terminalDirectionButton.getX()) {
            fieldLabel(graphics,"gui.rick_technology.source_portal_distance",x,lower+124);
            fieldLabel(graphics,"gui.rick_technology.blocks",x+43,lower+141);
        } else {
            fieldLabel(graphics,"gui.rick_technology.distance_with_unit",x,lower+124);
        }
        if(randomError!=null){
            String error = font.plainSubstrByWidth(randomError.getString(), w);
            graphics.drawString(font,error,x+w-font.width(error),lower+162,0xfff88980,true);
        }
        int line=topPos+imageHeight-15;
        for (var source : statusRows) {
            PanelStatus status=source.get();
            if(status==null)continue;
            if(status.fraction()>=0)graphics.fill(x,line+9,x+Math.round(w*Mth.clamp(status.fraction(),0,1)),line+10,status.color());
            graphics.drawString(font,font.plainSubstrByWidth(status.text().getString(),w),x,line,PortalConsole.TEXT,false);
            line-=12;
            if(line<lower+202)break;
        }
    }
    @Override protected void renderLabels(GuiGraphics g,int mouseX,int mouseY) {}

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        PortalConsole.backdrop(graphics);
        super.render(graphics, mouseX, mouseY, partialTick);
        renderTooltip(graphics, mouseX, mouseY);
        console.dashboard.tooltip(graphics,font,mouseX,mouseY);
    }
}
