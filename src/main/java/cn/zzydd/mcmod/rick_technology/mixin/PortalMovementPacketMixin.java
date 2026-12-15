package cn.zzydd.mcmod.rick_technology.mixin;

import cn.zzydd.mcmod.rick_technology.portal.PortalGameEvents;
import cn.zzydd.mcmod.rick_technology.portal.PortalPeek;
import net.minecraft.network.protocol.game.ClientboundMoveVehiclePacket;
import net.minecraft.network.protocol.game.ServerboundMoveVehiclePacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.RelativeMovement;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Set;

/** Capture on the game thread and consume only at vanilla's successful movement commit.
 * Rejected packets, pending teleport acknowledgements and passenger look packets skip that write. */
@Mixin(value = ServerGamePacketListenerImpl.class, remap = false)
public abstract class PortalMovementPacketMixin {
    @Unique private Vec3 rickTechnology$start;
    @Unique private int rickTechnology$moverId;
    @Unique private ResourceKey<Level> rickTechnology$dimension;

    // Vanilla compares speed to vehicleFirstGood and collision deltas to vehicleLastGood.
    // Both refer to the packet's pre-portal position until the next connection tick.
    @Shadow private double f_9760_, f_9761_, f_9762_; // vehicleFirstGoodX/Y/Z
    @Shadow private double f_9763_, f_9764_, f_9765_; // vehicleLastGoodX/Y/Z
    @Unique private Vec3 rickTechnology$vehicleCorrection;
    @Unique private int rickTechnology$correctedVehicle;
    @Unique private int rickTechnology$correctionTick;

    @Inject(method = {"m_7185_", "m_5659_"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/network/protocol/PacketUtils;m_131359_(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/server/level/ServerLevel;)V",
            shift = At.Shift.AFTER), require = 2)
    private void rickTechnology$beforeMovement(CallbackInfo ci) {
        Entity mover = ((ServerGamePacketListenerImpl)(Object)this).player.getRootVehicle();
        if (mover.getId() != rickTechnology$correctedVehicle) rickTechnology$vehicleCorrection = null;
        rickTechnology$start = mover.position();
        rickTechnology$moverId = mover.getId();
        rickTechnology$dimension = mover.level().dimension();
    }

    @Inject(method = "m_7185_", at = @At(value = "FIELD", opcode = Opcodes.PUTFIELD,
            target = "Lnet/minecraft/server/network/ServerGamePacketListenerImpl;f_9758_:D", shift = At.Shift.AFTER))
    private void rickTechnology$acceptedWalk(CallbackInfo ci) {
        rickTechnology$checkPortal(((ServerGamePacketListenerImpl)(Object)this).player);
    }

    @Inject(method = "m_9780_(DDDFFLjava/util/Set;)V", at = @At("HEAD"))
    private void rickTechnology$beforeTeleport(double x, double y, double z, float yaw, float pitch,
                                              Set<RelativeMovement> relative, CallbackInfo ci) {
        var player = ((ServerGamePacketListenerImpl)(Object)this).player;
        if (x != (relative.contains(RelativeMovement.X) ? 0 : player.getX())
                || y != (relative.contains(RelativeMovement.Y) ? 0 : player.getY())
                || z != (relative.contains(RelativeMovement.Z) ? 0 : player.getZ())) PortalPeek.externalTeleport(player);
    }

    @Inject(method = "m_5659_", at = @At(value = "FIELD", opcode = Opcodes.PUTFIELD,
            target = "Lnet/minecraft/server/network/ServerGamePacketListenerImpl;f_9765_:D", shift = At.Shift.AFTER))
    private void rickTechnology$acceptedRide(CallbackInfo ci) {
        var listener = (ServerGamePacketListenerImpl)(Object)this;
        var vehicle = listener.player.getRootVehicle();
        Vec3 accepted = vehicle.position();
        rickTechnology$checkPortal(vehicle);
        if (!accepted.equals(vehicle.position()) && vehicle.getControllingPassenger() == listener.player
                && vehicle.level() == listener.player.level() && !vehicle.isRemoved()) {
            f_9760_ = f_9763_ = vehicle.getX();
            f_9761_ = f_9764_ = vehicle.getY();
            f_9762_ = f_9765_ = vehicle.getZ();
            rickTechnology$sendVehicleCorrection(listener, vehicle);
        }
    }

    // A controlling client ignores the ordinary tracked entity's movement. Its vanilla
    // MoveVehicle correction handler immediately echoes the exact position back. Until then,
    // queued movement from the old side must not pull the boat through the same portal again.
    // This site is after the packet validity and controlling-passenger checks.
    @Inject(method = "m_5659_", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/world/entity/Entity;m_20185_()D"), cancellable = true)
    private void rickTechnology$awaitCorrectedRide(ServerboundMoveVehiclePacket packet, CallbackInfo ci) {
        Vec3 expected = rickTechnology$vehicleCorrection;
        if (expected == null) return;
        var listener = (ServerGamePacketListenerImpl)(Object)this;
        if (expected.distanceToSqr(packet.getX(), packet.getY(), packet.getZ()) < 1e-12) {
            rickTechnology$vehicleCorrection = null;
        } else {
            if (listener.player.tickCount - rickTechnology$correctionTick >= 20)
                rickTechnology$sendVehicleCorrection(listener, listener.player.getRootVehicle());
            ci.cancel();
        }
    }

    @Unique private void rickTechnology$sendVehicleCorrection(ServerGamePacketListenerImpl listener, Entity vehicle) {
        rickTechnology$vehicleCorrection = vehicle.position();
        rickTechnology$correctedVehicle = vehicle.getId();
        rickTechnology$correctionTick = listener.player.tickCount;
        listener.send(new ClientboundMoveVehiclePacket(vehicle));
    }

    @Unique private void rickTechnology$checkPortal(Entity mover) {
        Vec3 from = rickTechnology$start;
        rickTechnology$start = null;
        if (from != null && mover.getId() == rickTechnology$moverId
                && mover.level().dimension().equals(rickTechnology$dimension)) {
            PortalGameEvents.acceptedMovement(mover, from);
        }
    }
}
