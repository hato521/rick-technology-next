package cn.zzydd.mcmod.rick_technology.client.api;

import net.minecraft.resources.ResourceLocation;

import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.concurrent.CopyOnWriteArrayList;
import cn.zzydd.mcmod.rick_technology.client.screen.GearOverlay;
import cn.zzydd.mcmod.rick_technology.client.screen.PortalGunScreen;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.UnaryOperator;

public final class RickTechnologyClientApi {
    private record HeldAppearance(net.minecraft.world.item.ItemStack stack,net.minecraft.world.item.ItemDisplayContext view){}
    private static HeldAppearance heldAppearance;
    /** A rig that has applied its own first-person transform draws the baked body using NONE.
     * Preserve the real local display hand only for that exact render call, including nested renders. */
    public static void withHeldAppearance(net.minecraft.world.item.ItemStack stack,boolean right,Runnable draw){
        var previous=heldAppearance;
        heldAppearance=new HeldAppearance(stack,right?net.minecraft.world.item.ItemDisplayContext.FIRST_PERSON_RIGHT_HAND:
                net.minecraft.world.item.ItemDisplayContext.FIRST_PERSON_LEFT_HAND);
        try{draw.run();}finally{heldAppearance=previous;}
    }
    public static net.minecraft.world.item.ItemDisplayContext appearanceView(net.minecraft.world.item.ItemStack stack,net.minecraft.world.item.ItemDisplayContext nativeView){
        return nativeView==net.minecraft.world.item.ItemDisplayContext.NONE && heldAppearance!=null && heldAppearance.stack()==stack?
                heldAppearance.view():nativeView;
    }
    /** Read-only render-thread contributions. Only the real local first-person hand is queried for a target.
     * A provider returns null for unknown state. No target lookup, intent consumption or ID creation. */
    public interface GunAppearance {
        default String mode(net.minecraft.world.item.ItemStack stack){return null;}
        default boolean previewOnly(){return false;}
        default GunReadout inputReadout(net.minecraft.world.item.ItemStack stack,net.minecraft.world.InteractionHand hand){return null;}
        default String target(net.minecraft.world.item.ItemStack stack,net.minecraft.world.InteractionHand hand){return null;}
        default Object identity(net.minecraft.world.item.ItemStack stack){return null;}
        /** Format a server-selected private timer. Called only for the matching held identity.
         * Return null for an unknown key or a locally removed module. */
        default GunReadout ownerTimer(net.minecraft.world.item.ItemStack stack,ResourceLocation key,int ticks){return null;}
        /** Return null to keep the native liquid/FE page. hand is null for publicly visible views. */
        default GunReadout readout(net.minecraft.world.item.ItemStack stack,net.minecraft.world.InteractionHand hand,int equipChoice){
            String target=hand==null?null:target(stack,hand);
            String label=target!=null?target:mode(stack);
            return label==null?null:GunReadout.text(label);
        }
    }
    public enum GunGlyph { TEXT, SLEEP, UNAVAILABLE, OVERHEATED, JAMMED, NO_FLUID, NO_POWER, ICON, LOADING, PASS, WALL, TIMER }
    public enum ScreenPriority { LOW, MEDIUM, HIGH }

    /** Icons use a square resource texture. White pixels take the screen ink and transparent pixels show the glass. */
    public record GunReadout(GunGlyph art,String first,String second,ScreenPriority priority,ResourceLocation texture,long startTick) {
        public GunReadout(GunGlyph art,String first,String second,ScreenPriority priority,ResourceLocation texture) {
            this(art,first,second,priority,texture,0);
        }
        public GunReadout {
            Objects.requireNonNull(art); Objects.requireNonNull(priority);
            Objects.requireNonNull(first); Objects.requireNonNull(second);
            if (art==GunGlyph.ICON || art==GunGlyph.TIMER) Objects.requireNonNull(texture,"screen icon texture");
        }
        public GunReadout(GunGlyph art,String first,String second) {
            this(art,first,second,switch (art) {
                case UNAVAILABLE, OVERHEATED, JAMMED, NO_FLUID, NO_POWER -> ScreenPriority.HIGH;
                default -> ScreenPriority.LOW;
            },null);
        }
        public static GunReadout text(String line){return new GunReadout(GunGlyph.TEXT,line,"");}
        public static GunReadout value(String unit,String number){return new GunReadout(GunGlyph.TEXT,unit,number);}
        public static GunReadout glyph(GunGlyph art){return new GunReadout(art,"","");}
        public static GunReadout icon(ResourceLocation texture,ScreenPriority priority){
            return new GunReadout(GunGlyph.ICON,"","",priority,texture);
        }
        /** Monochrome icon above an hourglass and time. The optional badge sits beside the icon. */
        public static GunReadout timer(ResourceLocation texture,String badge,String time){
            return new GunReadout(GunGlyph.TIMER,badge,time,ScreenPriority.MEDIUM,texture);
        }
        public GunReadout withPriority(ScreenPriority value){return new GunReadout(art,first,second,value,texture);}
        // Known blockers keep their agreed precedence even if two extensions contribute warnings.
        public int order(){
            if (priority!=ScreenPriority.HIGH) return priority.ordinal();
            return switch(art) {
                case OVERHEATED -> 7;
                case JAMMED -> 6;
                case NO_FLUID -> 5;
                case NO_POWER -> 4;
                default -> 3;
            };
        }
    }

    @FunctionalInterface
    public interface GunScreenProvider {
        /** Render-thread read only. Return null to pass. hand is null for an observer or displayed item. */
        GunReadout readout(net.minecraft.world.item.ItemStack stack,net.minecraft.world.InteractionHand hand,int equipChoice);
    }
    /** Highest priority wins, with registration order breaking ties. A provider needs only its own assets. */
    public static void registerGunScreen(GunScreenProvider provider){
        Objects.requireNonNull(provider);
        registerGunAppearance(new GunAppearance(){
            @Override public GunReadout readout(net.minecraft.world.item.ItemStack stack,net.minecraft.world.InteractionHand hand,int choice){
                return provider.readout(stack,hand,choice);
            }
        });
    }
    public static GunReadout appearanceReadout(net.minecraft.world.item.ItemStack stack,net.minecraft.world.InteractionHand hand,int choice){
        return appearanceReadout(stack,hand,choice,false);
    }
    public static GunReadout appearanceReadout(net.minecraft.world.item.ItemStack stack,net.minecraft.world.InteractionHand hand,int choice,boolean live){
        GunReadout selected=null;
        for(var p:GUN_APPEARANCE){
            if (live && p.previewOnly()) continue;
            var page=p.readout(stack,hand,choice);
            if(page!=null && (selected==null || page.order()>selected.order())) selected=page;
        }
        return selected;
    }
    private static final java.util.List<GunAppearance> GUN_APPEARANCE=new java.util.concurrent.CopyOnWriteArrayList<>();
    public static void registerGunAppearance(GunAppearance provider){GUN_APPEARANCE.add(java.util.Objects.requireNonNull(provider));}
    public static GunReadout ownerTimer(net.minecraft.world.item.ItemStack stack,ResourceLocation key,java.util.UUID id,int ticks){
        for(var provider:GUN_APPEARANCE){
            if(!id.equals(provider.identity(stack)))continue;
            var page=provider.ownerTimer(stack,key,ticks);
            if(page!=null)return page;
        }
        return null;
    }
    public static GunReadout inputReadout(net.minecraft.world.item.ItemStack stack,net.minecraft.world.InteractionHand hand){
        for(var provider:GUN_APPEARANCE){
            var page=provider.inputReadout(stack,hand);
            if(page!=null && page.priority()!=ScreenPriority.HIGH)return page;
        }
        return null;
    }
    public static String appearanceMode(net.minecraft.world.item.ItemStack stack){
        for(var p:GUN_APPEARANCE){String mode=p.mode(stack);if(mode!=null)return mode;}
        return "PORTAL";
    }
    public static String appearanceTarget(net.minecraft.world.item.ItemStack stack,net.minecraft.world.InteractionHand hand){
        for(var p:GUN_APPEARANCE){String value=p.target(stack,hand);if(value!=null)return value;}
        return null;
    }
    public static Object appearanceIdentity(net.minecraft.world.item.ItemStack stack){
        for(var p:GUN_APPEARANCE){Object value=p.identity(stack);if(value!=null)return value;}
        return null;
    }
    /** Each registered action occupies one header square. Registration order is stable across pages. */
    private static final java.util.List<BiConsumer<PortalGunScreen,GearOverlay.Form>> GUN_SETTINGS=new CopyOnWriteArrayList<>();

    /** The provider contributes settings for the actual held gun's native gear popup. */
    public static void registerGunSettings(BiConsumer<PortalGunScreen,GearOverlay.Form> provider) {
        GUN_SETTINGS.add(Objects.requireNonNull(provider));
    }

    public static GearOverlay.Form gunSettings(PortalGunScreen screen, GearOverlay.Form form) {
        GUN_SETTINGS.forEach(provider -> provider.accept(screen, form));
        return form;
    }

    public record ToolbarAction(ResourceLocation id, net.minecraft.network.chat.Component label,
            java.util.function.Supplier<net.minecraft.world.item.ItemStack> icon,
            java.util.function.Consumer<net.minecraft.world.InteractionHand> invoke) {}
    private static final java.util.Map<ResourceLocation, ToolbarAction> TOOLBAR = new java.util.LinkedHashMap<>();
    private static final java.util.Map<ResourceLocation,java.util.function.Function<net.minecraft.world.InteractionHand,cn.zzydd.mcmod.rick_technology.client.screen.GearOverlay.Form>> TOOLBAR_FORMS = new java.util.HashMap<>();
    /** A toolbar action may use the shared reversible settings popup in place of navigating to its own screen. */
    public static synchronized void registerToolbarForm(ResourceLocation id,net.minecraft.network.chat.Component label,
            java.util.function.Supplier<net.minecraft.world.item.ItemStack> icon,
            java.util.function.Function<net.minecraft.world.InteractionHand,cn.zzydd.mcmod.rick_technology.client.screen.GearOverlay.Form> form) {
        Objects.requireNonNull(form);
        registerToolbarAction(new ToolbarAction(id,label,icon,hand->{}));TOOLBAR_FORMS.put(id,form);
    }
    public static synchronized java.util.function.Function<net.minecraft.world.InteractionHand,cn.zzydd.mcmod.rick_technology.client.screen.GearOverlay.Form> toolbarForm(ResourceLocation id) {
        return TOOLBAR_FORMS.get(id);
    }
    public static synchronized void registerToolbarAction(ToolbarAction action) {
        Objects.requireNonNull(action.id()); Objects.requireNonNull(action.label());
        Objects.requireNonNull(action.icon()); Objects.requireNonNull(action.invoke());
        if (TOOLBAR.putIfAbsent(action.id(), action) != null) throw new IllegalArgumentException("Duplicate toolbar action " + action.id());
    }
    public static synchronized java.util.List<ToolbarAction> toolbarActions() { return java.util.List.copyOf(TOOLBAR.values()); }
    private static final java.util.List<PortalGunScreenExtension> SCREENS = new java.util.concurrent.CopyOnWriteArrayList<>();
    private static final java.util.List<UnaryOperator<ResourceLocation>> DIMENSIONS = new java.util.concurrent.CopyOnWriteArrayList<>();
    private static final java.util.List<Function<ResourceLocation, Optional<ExternalSaveDisplayInfo>>> SAVES =
            new java.util.concurrent.CopyOnWriteArrayList<>();

    /** Client setup registration is additive. Providers run in registration order on each new screen. */
    public static void registerPortalGunScreenExtension(PortalGunScreenExtension extension) {
        SCREENS.add(Objects.requireNonNull(extension));
    }

    public static PortalGunScreenExtension portalGunScreenExtension() {
        return screen -> SCREENS.forEach(extension -> extension.initialize(screen));
    }

    public static void registerDimensionDisplayResolver(UnaryOperator<ResourceLocation> resolver) {
        DIMENSIONS.add(Objects.requireNonNull(resolver));
    }

    public static ResourceLocation displayDimension(ResourceLocation dimension) {
        for (var resolver : DIMENSIONS) {
            var mapped = resolver.apply(dimension);
            if (!dimension.equals(mapped)) return mapped;
        }
        return dimension;
    }

    public static void registerExternalSaveDisplayResolver(Function<ResourceLocation, Optional<ExternalSaveDisplayInfo>> resolver) {
        SAVES.add(Objects.requireNonNull(resolver));
    }

    public static Optional<ExternalSaveDisplayInfo> externalSaveDisplayInfo(ResourceLocation dimension) {
        for (var resolver : SAVES) {
            var match = resolver.apply(dimension);
            if (match.isPresent()) return match;
        }
        return Optional.empty();
    }

    /** Contributors own only their dimensions. Native dimension rows and synthetic target drafts
     * are distinct: a confirmed parallel target may be displayed without polluting the native wheel. */
    public interface PanelDimensions {
        default java.util.List<ResourceLocation> additional(cn.zzydd.mcmod.rick_technology.client.screen.PortalGunScreen screen) { return java.util.List.of(); }
        default boolean list(ResourceLocation id) { return true; }
        default boolean confirm(ResourceLocation id) { return true; }
        default net.minecraft.network.chat.Component label(ResourceLocation id) { return null; }
    }
    private static final java.util.List<PanelDimensions> PANEL_DIMENSIONS = new java.util.concurrent.CopyOnWriteArrayList<>();
    public static void registerPanelDimensions(PanelDimensions provider) { PANEL_DIMENSIONS.add(Objects.requireNonNull(provider)); }
    public static java.util.List<PanelDimensions> panelDimensions() { return java.util.List.copyOf(PANEL_DIMENSIONS); }

    public record ExternalSaveDisplayInfo(String name, String folder) {
    }

    private RickTechnologyClientApi() {
    }
}
