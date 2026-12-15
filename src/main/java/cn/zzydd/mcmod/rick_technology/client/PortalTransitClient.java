package cn.zzydd.mcmod.rick_technology.client;

import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import cn.zzydd.mcmod.rick_technology.client.screen.GearPreferences;
import cn.zzydd.mcmod.rick_technology.client.peek.PortalPeekClient;
import cn.zzydd.mcmod.rick_technology.client.snapshot.SceneCapture;
import cn.zzydd.mcmod.rick_technology.network.PortalVisualPacket;
import cn.zzydd.mcmod.rick_technology.portal.PortalVisuals;
import cn.zzydd.mcmod.rick_technology.registry.ModSoundEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Vector3f;

import java.util.*;

@Mod.EventBusSubscriber(modid=RickPortalTechnology.MOD_ID, value=Dist.CLIENT)
public final class PortalTransitClient {
    public record Effect(PortalVisualPacket packet, long began) {
        public float age(float partial) { return tick - began + partial; }
        public float strength() { return visualStrength(); }
        public float envelope(float partial) {
            float t = age(partial);
            return Mth.clamp(t / 2, 0, 1) * Mth.clamp((PortalVisuals.TICKS - t) / 4, 0, 1) * strength();
        }
    }
    public record Dent(float x, float y, float depth, float pull, boolean outlet, boolean held,
                       cn.zzydd.mcmod.rick_technology.client.render.PortalHeadContact contact, float motion) {
        public Dent(float x, float y, float depth, float pull) { this(x,y,depth,pull,false,false,null,1); }
        public Dent(float x, float y, float depth, float pull, boolean outlet, boolean held) {
            this(x,y,depth,pull,outlet,held,null,1);
        }
    }
    public record Membrane(Dent first, Dent second, List<Dent> observationContacts) {
        public Membrane(Dent first, Dent second) {
            this(first, second, List.of());
        }
    }
    private record Impulse(PortalVisualPacket.Pressure pressure, long began) {
        Dent at(float partial, float strength) {
            float age = tick - began + partial;
            if (age <= 0 || age >= SETTLED) return null;
            // The first lobe goes with the traveller. The smaller second lobe crosses the resting plane.
            float stroke = age < 5 ? .88F * Mth.sin(age * Mth.PI / 5)
                    : -.31F * Mth.sin((age - 5) * Mth.PI / (SETTLED - 5));
            float pull = stroke * strength;
            return Math.abs(pull) < .008F ? null
                    : new Dent(pressure.x(), pressure.y(), pull * pressure.sign(), pull);
        }
    }
    private record Presses(Impulse latest, Impulse previous) {}
    private static final float SETTLED = 9.5F;
    private static final Map<UUID,Effect> contacts = new LinkedHashMap<>();
    private static final Map<UUID,Effect> actorEffects = new HashMap<>();
    private static final Map<UUID,Presses> membranes = new HashMap<>();
    private static final Map<UUID,PortalVisualPacket> arrivals = new LinkedHashMap<>();
    private static final Map<UUID,Long> delivered = new HashMap<>();
    private static final Set<UUID> localTransits = new LinkedHashSet<>();
    private static long tick;
    private PortalTransitClient() {}

    private static float visualStrength() {
        return switch (GearPreferences.transit()) {
            case 0 -> 0F;
            case 1 -> .32F;
            case 3 -> 1.42F;
            default -> 1F;
        };
    }

    /** Decorative animation follows the local render clock, including across server time corrections. */
    public static long presentationTick() { return tick; }

    public static void receive(PortalVisualPacket packet) {
        if (packet.age() >= PortalVisuals.TICKS || arrivals.containsKey(packet.id())
                || delivered.putIfAbsent(packet.id(), tick) != null) return;
        Minecraft mc = Minecraft.getInstance();
        boolean transit = !packet.contact() && !packet.source().id().equals(packet.destination().id());
        if (transit && mc.player != null && packet.actors().contains(mc.player.getUUID())) {
            // Late tracking is timed by the server. Keep local IDs across slow server ticks.
            if (!localTransits.add(packet.id())) return;
            if (localTransits.size() > 64) localTransits.remove(localTransits.iterator().next());
            // Respawn and chunk loading can cover the full eleven-tick effect. Start the local
            // traveller's clock and sound on the first visible frame of the actual destination.
            arrivals.values().removeIf(old -> !old.destination().dimension().equals(packet.destination().dimension()));
            arrivals.put(packet.id(), packet);
            push(packet.source(), packet.age());
            if (sameWorld(packet)) push(packet.destination(), packet.age());
            return;
        }
        if (!packet.contact()) {
            push(packet.source(), packet.age());
            if (!packet.source().id().equals(packet.destination().id())) push(packet.destination(), packet.age());
        }
        startEffect(packet, packet.age());
    }

    @SubscribeEvent public static void visibleWorld(RenderLevelStageEvent event) {
        if (arrivals.isEmpty() || PortalPeekClient.inView() || event.getStage() != RenderLevelStageEvent.Stage.AFTER_SKY) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.getOverlay() != null || mc.screen instanceof ReceivingLevelScreen) return;
        var it = arrivals.values().iterator();
        while (it.hasNext()) {
            var packet = it.next();
            if (!mc.level.dimension().location().equals(packet.destination().dimension())) continue;
            it.remove();
            delivered.put(packet.id(), tick);
            mc.getSoundManager().play(new SimpleSoundInstance(ModSoundEvents.PORTAL_TRAVEL.get().getLocation(),
                    SoundSource.PLAYERS, 1, 1, SoundInstance.createUnseededRandom(), false, 0,
                    SoundInstance.Attenuation.NONE, 0, 0, 0, true));
            if (!sameWorld(packet)) push(packet.destination(), 0);
            startEffect(packet, 0);
        }
    }

    private static void startEffect(PortalVisualPacket packet, int age) {
        if (GearPreferences.transit() == 0) return;
        Effect effect = new Effect(packet, tick - age);
        if (packet.contact()) {
            contacts.put(packet.id(), effect);
        } else {
            for (UUID actor : packet.actors()) {
                actorEffects.compute(actor, (id, old) -> old == null || effect.began >= old.began ? effect : old);
            }
        }
    }

    private static boolean sameWorld(PortalVisualPacket packet) {
        return packet.source().dimension().equals(packet.destination().dimension());
    }

    private static void push(PortalVisualPacket.Face face, int age) {
        if (face.pressure().sign() == 0 || age >= SETTLED || GearPreferences.transit() == 0) return;
        Impulse next = new Impulse(face.pressure(), tick - age);
        // Keep at most two recent pushes per face. A delayed tracking packet cannot replace a newer push.
        membranes.compute(face.id(), (id, current) -> {
            if (current == null) return new Presses(next, null);
            if (next.began >= current.latest.began) return new Presses(next, current.latest);
            return current.previous == null || next.began >= current.previous.began
                    ? new Presses(current.latest, next) : current;
        });
    }

    public static Effect forActor(Entity entity) {
        if (entity == null || GearPreferences.transit() == 0 || SceneCapture.drawing()) return null;
        Effect effect = actorEffects.get(entity.getUUID());
        return effect != null && !effect.packet.simple() ? effect : null;
    }

    /** A damped stretch and rebound for the model pose, driven by successful transit only. */
    public static float elasticity(Entity entity, float partial) {
        if (actorEffects.isEmpty() || SceneCapture.drawing()) return 0;
        Effect effect = actorEffects.get(entity.getUUID());
        if (effect == null || GearPreferences.transit() == 0) return 0;
        float t = effect.age(partial) / 9.5F;
        if (t <= 0 || t >= 1) return 0;
        return .34F * Mth.sin(t * Mth.TWO_PI) * (1 - t) * effect.strength();
    }

    public static Membrane membrane(UUID portal, float partial) {
        var observationContacts = PortalPeekClient.dents(portal, partial);
        Presses presses = membranes.get(portal);
        float strength = visualStrength();
        Dent first = presses == null || strength == 0 ? null : presses.latest.at(partial, strength);
        Dent second = presses == null || presses.previous == null || strength == 0 ? null : presses.previous.at(partial, strength);
        return first == null && second == null && observationContacts.isEmpty() ? null
                : new Membrane(first, second, observationContacts);
    }

    @SubscribeEvent public static void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.isPaused() || mc.level == null) return;
        tick++;
        delivered.values().removeIf(when -> tick - when > PortalVisuals.TICKS + 2);
        if (GearPreferences.transit() == 0) {
            contacts.clear();
            actorEffects.clear();
            membranes.clear();
            return;
        }
        membranes.values().removeIf(presses -> tick - presses.latest.began >= SETTLED);
        actorEffects.values().removeIf(effect -> effect.age(0) >= PortalVisuals.TICKS);
        contacts.values().removeIf(effect -> effect.age(0) >= 2);
        for (Effect effect : contacts.values()) {
            var p = effect.packet;
            var face = p.source();
            if (effect.age(0) == 1 && mc.level.dimension().location().equals(face.dimension()))
                contactDust(mc, face.position(), p.color(), effect.strength());
        }
    }

    private static void contactDust(Minecraft mc, Vec3 pos, int rgb, float strength) {
        var random = mc.level.random;
        double angle = random.nextDouble()*Math.PI*2, radius = .2+random.nextDouble()*.52;
        var color = new Vector3f(((rgb>>16)&255)/255F, ((rgb>>8)&255)/255F, (rgb&255)/255F)
                .lerp(new Vector3f(1,1,1),random.nextFloat()*.72F);
        mc.level.addParticle(new DustParticleOptions(color,.28F+.35F*strength),
                pos.x+Math.cos(angle)*radius,pos.y+random.nextDouble()*.9-.45,pos.z+Math.sin(angle)*radius,
                Math.cos(angle)*.04,.045,Math.sin(angle)*.04);
    }

    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        cn.zzydd.mcmod.rick_technology.config.ServerConfig.disconnected();
        contacts.clear();
        actorEffects.clear();
        membranes.clear();
        arrivals.clear();
        delivered.clear();
        localTransits.clear();
        TransitView.release();
    }
}
