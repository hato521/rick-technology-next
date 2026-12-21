package cn.zzydd.mcmod.rick_technology.client.gun;

import cn.zzydd.mcmod.rick_technology.api.GunDisplay.*;
import cn.zzydd.mcmod.rick_technology.client.api.RickTechnologyClientApi;
import cn.zzydd.mcmod.rick_technology.client.api.RickTechnologyClientApi.*;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData;
import cn.zzydd.mcmod.rick_technology.network.GunScreenPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import java.util.*;

/** Public hand pages are addressed by holder and hand. Equipment packets may replace an
 * ItemStack object independently, so update the render lookup on each client tick. */
final class GunScreenState {
    private record Key(UUID player,InteractionHand hand) {}
    private final Map<Key,View> views=new HashMap<>();
    private final IdentityHashMap<ItemStack,View> equipped=new IdentityHashMap<>();
    private ClientLevel world;
    private static final class View {
        final GunScreenPacket packet;
        final GunReadout fixed;
        final ResourceLocation timer;
        final UUID timerGun;
        int missing;
        View(GunScreenPacket packet) {
            this.packet=packet;
            Page p=packet.page();
            timer=p.art()==Art.OWNER_TIMER?new ResourceLocation(p.first()):null;
            timerGun=timer==null?null:UUID.fromString(p.second());
            fixed=switch(p.art()) {
                case CLEAR, COUNTDOWN, AIMED_COUNTDOWN, OWNER_TIMER -> null;
                case TEXT -> GunReadout.value(p.first(),p.second()).withPriority(p.status()?ScreenPriority.MEDIUM:ScreenPriority.LOW);
                case ICON, DEPLOYED -> GunReadout.icon(new ResourceLocation(p.first()),ScreenPriority.MEDIUM);
                case LOW_ICON -> GunReadout.icon(new ResourceLocation(p.first()),ScreenPriority.LOW);
                case ACTION_COOLDOWN -> GunReadout.glyph(GunGlyph.UNAVAILABLE);
                case PASS,WALL,LOADING -> new GunReadout(GunGlyph.valueOf(p.art().name()),"","",ScreenPriority.LOW,null,p.clock());
                default -> GunReadout.glyph(GunGlyph.valueOf(p.art().name()));
            };
        }
        GunReadout read(Minecraft mc,ItemStack stack) {
            if (timer!=null) {
                // The equipment stream and page packets arrive independently. Do not flash an
                // old gun's timer on a replacement, a tracked player, or an inventory preview.
                if (mc.player==null || mc.level==null || !packet.owner().equals(mc.player.getUUID())
                        || mc.player.getItemInHand(packet.hand())!=stack
                        || packet.hand()==InteractionHand.MAIN_HAND && packet.slot()!=mc.player.getInventory().selected)
                    return null;
                long left=packet.page().clock()-mc.level.getGameTime();
                return left<=0?null:RickTechnologyClientApi.ownerTimer(stack,timer,timerGun,(int)Math.min(left,Integer.MAX_VALUE));
            }
            var art=packet.page().art();
            if (art==Art.AIMED_COUNTDOWN) return GunPortalCountdown.read(mc,packet.page().clock(),true);
            return art==Art.COUNTDOWN?GunPortalCountdown.read(mc,packet.page().clock()):fixed;
        }
    }
    private void world(ClientLevel current) {
        if (world!=current) { world=current; views.clear(); equipped.clear(); }
    }
    void receive(GunScreenPacket packet) {
        var mc=Minecraft.getInstance();
        world(mc.level);
        if (world==null) return;
        var key=new Key(packet.owner(),packet.hand());
        if (packet.page().art()==Art.CLEAR) views.remove(key);
        else views.put(key,new View(packet));
    }
    void tick() {
        var mc=Minecraft.getInstance();
        world(mc.level);
        equipped.clear();
        if (world==null) return;
        for (var iterator=views.entrySet().iterator();iterator.hasNext();) {
            var entry=iterator.next();
            var view=entry.getValue();
            var entity=world.getEntity(view.packet.entityId());
            // A start-tracking snapshot can arrive before vanilla's spawn/equipment.
            if (!(entity instanceof Player holder) || !holder.getUUID().equals(entry.getKey().player())) {
                if (++view.missing>40) iterator.remove();
                continue;
            }
            view.missing=0;
            ItemStack stack=holder.getItemInHand(entry.getKey().hand());
            if (!stack.isEmpty()) equipped.put(stack,view);
        }
    }
    GunReadout read(ItemStack stack,ItemDisplayContext context) {
        var mc=Minecraft.getInstance();
        InteractionHand hand=null;
        View view=null;
        if (mc.player!=null && context.firstPerson()) {
            boolean main=(context==ItemDisplayContext.FIRST_PERSON_RIGHT_HAND)==(mc.player.getMainArm()==HumanoidArm.RIGHT);
            var side=main?InteractionHand.MAIN_HAND:InteractionHand.OFF_HAND;
            var held=mc.player.getItemInHand(side);
            var id=RickTechnologyClientApi.appearanceIdentity(stack);
            if (held==stack || held.getItem()==stack.getItem() && id!=null && id.equals(RickTechnologyClientApi.appearanceIdentity(held))) {
                hand=side; stack=held;
                view=views.get(new Key(mc.player.getUUID(),hand));
                if (view!=null && main && view.packet.slot()!=mc.player.getInventory().selected) view=null;
            }
        } else if (context==ItemDisplayContext.THIRD_PERSON_LEFT_HAND || context==ItemDisplayContext.THIRD_PERSON_RIGHT_HAND) {
            view=equipped.get(stack);
        }
        // The private camera choice takes precedence only on the local holder's actual gun.
        // An observer still sees the public hand page, including specialty feedback and alerts.
        if (mc.player!=null && (hand!=null ||
                (context==ItemDisplayContext.THIRD_PERSON_LEFT_HAND || context==ItemDisplayContext.THIRD_PERSON_RIGHT_HAND)
                && (stack==mc.player.getMainHandItem() || stack==mc.player.getOffhandItem()))) {
            var aimed=GunPortalCountdown.aimed(mc);
            if (aimed!=null) return aimed;
        }
        if (view!=null) {
            var page=view.read(mc,stack);
            var art=view.packet.page().art();
            if (page!=null && (art==Art.COUNTDOWN || art==Art.AIMED_COUNTDOWN || art==Art.LOADING || art==Art.PASS || art==Art.WALL || art==Art.DEPLOYED)) return page;
            var extra=RickTechnologyClientApi.appearanceReadout(stack,hand,view.packet.equipChoice(),true);
            if (mc.player!=null && stack==mc.player.getMainHandItem() && (hand!=null || equipped.get(stack)==view)
                    && view.packet.page().acceptsInput()) {
                var input=RickTechnologyClientApi.inputReadout(stack,InteractionHand.MAIN_HAND);
                if(input!=null && (extra==null || extra.order()<=input.order()))return input;
                if(input!=null)return extra;
            }
            if (extra!=null && (page==null || extra.order()>page.order())) return extra;
            if (page!=null) return page;
        }
        if (hand!=null && view==null) {
            var previous=GunPortalCountdown.read(mc);
            if (previous!=null) return previous;
        }
        var preview=RickTechnologyClientApi.appearanceReadout(stack,hand,0);
        return preview!=null?preview:GunReadout.value("LIQ",Integer.toString(Math.max(0,PortalGunData.fluid(stack))));
    }
}
