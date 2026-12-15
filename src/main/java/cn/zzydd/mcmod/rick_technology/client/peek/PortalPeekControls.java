package cn.zzydd.mcmod.rick_technology.client.peek;

import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import cn.zzydd.mcmod.rick_technology.network.PortalPeekInput;
import cn.zzydd.mcmod.rick_technology.portal.PortalEntity;
import cn.zzydd.mcmod.rick_technology.portal.PortalPeek;
import cn.zzydd.mcmod.rick_technology.portal.PortalPeekContact;
import cn.zzydd.mcmod.rick_technology.portal.PortalPeekContact.Lens;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

import java.util.UUID;

@Mod.EventBusSubscriber(modid = RickPortalTechnology.MOD_ID, value = Dist.CLIENT)
public final class PortalPeekControls {
    private static final int HEARTBEAT_TICKS = 5;
    private static final double EPSILON = 1e-6;
    private static LocalPlayer owner;
    private static int keys;
    private static int lastSent = -1;
    private static int nextSend;
    private static Contact contact;
    private static Lens renderedLens = Lens.STANDARD;
    private static Lens sentLens = Lens.STANDARD;

    private PortalPeekControls() {}

    private static final class Contact {
        final int portalId;
        final boolean front;
        final int predictedAt;
        final double scale;
        UUID id;
        boolean wall;
        int inheritedForward;
        int forceUntil = -1;
        Vec3 force = Vec3.ZERO;

        Contact(int portalId, boolean front, int predictedAt, double scale, boolean wall) {
            this.portalId = portalId;
            this.front = front;
            this.predictedAt = predictedAt;
            this.scale = scale;
            this.wall = wall;
            inheritedForward = keys & PortalPeek.FORWARD;
        }
    }

    private static void reset(LocalPlayer player) {
        if (player == owner) return;
        owner = player;
        contact = null;
        keys = 0;
        lastSent = -1;
        nextSend = 0;
    }

    public static void receive(UUID id, int portalId, boolean front, boolean wall) {
        LocalPlayer player = Minecraft.getInstance().player;
        reset(player);
        if (player == null) return;
        if (portalId < 0) {
            if (contact != null && id.equals(contact.id)) contact = null;
            return;
        }
        if (contact == null || contact.portalId != portalId || contact.front != front) {
            double scale = player.level().getEntity(portalId) instanceof PortalEntity portal ? portal.visualScale(0) : 1;
            contact = new Contact(portalId, front, player.tickCount, scale, wall);
        }
        contact.id = id;
        contact.wall = wall;
    }

    public static boolean observing() { return contact != null; }

    @SubscribeEvent
    public static void forwardKey(InputEvent.Key event) {
        if (Minecraft.getInstance().options.keyUp.matches(event.getKey(), event.getScanCode())) forwardEdge(event.getAction());
    }

    @SubscribeEvent
    public static void forwardMouse(InputEvent.MouseButton.Post event) {
        if (Minecraft.getInstance().options.keyUp.matchesMouse(event.getButton())) forwardEdge(event.getAction());
    }

    private static void forwardEdge(int action) {
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (contact == null || player == null || minecraft.screen != null || !minecraft.isWindowActive()) return;
        if (action == GLFW.GLFW_PRESS) keys |= PortalPeek.FORWARD;
        else if (action == GLFW.GLFW_RELEASE) keys &= ~PortalPeek.FORWARD;
        else return;
        contact.inheritedForward &= keys;
        send(player);
    }

    public static void impulse(LocalPlayer player, Vec3 impulse) {
        reset(player);
        if (contact != null && impulse.lengthSqr() > EPSILON * EPSILON) {
            contact.force = impulse.normalize();
            contact.forceUntil = player.tickCount + 8;
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void lens(ViewportEvent.ComputeFov event) {
        if (!event.usedConfiguredFov() || contact != null) return;
        var window = Minecraft.getInstance().getWindow();
        renderedLens = new Lens(event.getFOV(), (double)window.getWidth() / Math.max(1, window.getHeight()));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void input(MovementInputUpdateEvent event) {
        if (!(event.getEntity() instanceof LocalPlayer player)) return;
        var minecraft = Minecraft.getInstance();
        reset(player);
        Input input = event.getInput();
        keys = minecraft.screen == null && minecraft.isWindowActive() ? read(input) : 0;
        send(player);
        if (contact != null) {
            contact.inheritedForward &= keys;
            if (contact.inheritedForward != 0 && input.forwardImpulse > 0) input.forwardImpulse = 0;
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void blockInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        if (observing() || PortalPeekClient.active()) {
            event.setSwingHand(false);
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        reset(player);
        if (player == null) return;
        if (minecraft.screen != null || !minecraft.isWindowActive()) {
            keys = 0;
            if (contact != null) contact.inheritedForward = 0;
            send(player);
        }
        if (contact != null && (!PortalPeekContact.walking(player)
                || contact.id == null && player.tickCount - contact.predictedAt > 8)) contact = null;
    }

    private static int read(Input input) {
        int keys = input.up ? PortalPeek.FORWARD : 0;
        if (input.left) keys |= PortalPeek.LEFT;
        if (input.down) keys |= PortalPeek.BACK;
        if (input.right) keys |= PortalPeek.RIGHT;
        if (input.shiftKeyDown) keys |= PortalPeek.SNEAK;
        if (input.jumping) keys |= PortalPeek.JUMP;
        return keys;
    }

    private static void send(LocalPlayer player) {
        boolean lensChanged = Math.abs(renderedLens.fov() - sentLens.fov()) > .5
                || Math.abs(renderedLens.aspect() - sentLens.aspect()) > .005;
        if (keys == lastSent && (keys == 0 || player.tickCount < nextSend && !lensChanged)) return;
        PortalPeekInput.sendKeys(keys, renderedLens);
        lastSent = keys;
        sentLens = renderedLens;
        nextSend = player.tickCount + HEARTBEAT_TICKS;
    }

    /** After vanilla block collision but before the result is applied and reported to the server. */
    public static Vec3 movement(LocalPlayer player, MoverType mover, Vec3 step) {
        reset(player);
        if (step.lengthSqr() < EPSILON * EPSILON || !PortalPeekContact.walking(player)) return step;
        if (contact != null && player.level().getEntity(contact.portalId) instanceof PortalEntity source) {
            double visible = source.phase() == PortalEntity.PHASE_CLOSING && !source.hasClosingPassage()
                    ? contact.scale : source.visualScale(0);
            // An ACK can arrive behind a vanilla transition or a late client motion packet.
            if (!PortalPeekContact.touching(source, player.getBoundingBox().inflate(.025), Math.max(visible, contact.scale), contact.wall)) {
                contact = null;
            } else {
                return lockedMovement(player, mover, step, source, visible);
            }
        }
        if ((keys & PortalPeek.SNEAK) == 0 || mover != MoverType.SELF && mover != MoverType.PLAYER) return step;
        var box = player.getDimensions(Pose.CROUCHING).makeBoundingBox(player.position());
        var nearby = player.level().getEntitiesOfClass(PortalEntity.class, box.expandTowards(step).inflate(.25));
        var hit = PortalPeekContact.first(player, box, step, PortalPeekContact.approachControls(keys, player.getYRot()),
                player.getLookAngle(), renderedLens, nearby, null);
        if (hit == null) return step;
        Vec3 clipped = step.scale(hit.time());
        // Starting from exact contact needs a real accepted motion segment. The server then
        // places the player back at the measured contact and confirms this prediction.
        if (clipped.lengthSqr() <= 4e-8) return step;
        var source = hit.portal();
        boolean front = hit.side().dot(Vec3.atLowerCornerOf(source.normal().getNormal())) > 0;
        contact = new Contact(source.getId(), front, player.tickCount, source.visualScale(0), hit.wall());
        return clipped;
    }

    private static Vec3 lockedMovement(LocalPlayer player, MoverType mover, Vec3 step, PortalEntity source, double scale) {
        Vec3 side = Vec3.atLowerCornerOf(source.normal().getNormal()).scale(contact.front ? 1 : -1);
        boolean externalMotion = mover == MoverType.PISTON || mover == MoverType.SHULKER
                || player.tickCount <= contact.forceUntil && step.dot(contact.force) > EPSILON;
        Vec3 intent = PortalPeekContact.controls(keys & ~contact.inheritedForward, player.getYRot());
        boolean intentional = intent.lengthSqr() > EPSILON && step.dot(intent) > EPSILON || (keys & PortalPeek.JUMP) != 0;
        if (!externalMotion && !intentional) return Vec3.ZERO;
        double alongSide = step.dot(side);
        if (!externalMotion && alongSide < 0) step = step.subtract(side.scale(alongSide));
        if (step.lengthSqr() > EPSILON * EPSILON && (alongSide >= 0 || !externalMotion)
                && !PortalPeekContact.touching(source, player.getBoundingBox().move(step), scale, contact.wall)) contact = null;
        return step;
    }
}
