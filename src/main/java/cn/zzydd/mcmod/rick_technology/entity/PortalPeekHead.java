package cn.zzydd.mcmod.rick_technology.entity;

import cn.zzydd.mcmod.rick_technology.portal.PortalPeek;
import cn.zzydd.mcmod.rick_technology.portal.PortalPeekSurface;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.util.Mth;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.Team;
import net.minecraftforge.network.NetworkHooks;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** The exit hitbox belongs to one observation. It has no inventory, death, player ticket or saved identity. */
public final class PortalPeekHead extends LivingEntity {
    private static final EntityDataAccessor<Optional<UUID>> OWNER =
            SynchedEntityData.defineId(PortalPeekHead.class, EntityDataSerializers.OPTIONAL_UUID);
    private static final EntityDataAccessor<String> NAME =
            SynchedEntityData.defineId(PortalPeekHead.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<ItemStack> HELMET =
            SynchedEntityData.defineId(PortalPeekHead.class, EntityDataSerializers.ITEM_STACK);
    private static final EntityDataAccessor<Boolean> HAT =
            SynchedEntityData.defineId(PortalPeekHead.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<CompoundTag> DRAW_POSE =
            SynchedEntityData.defineId(PortalPeekHead.class, EntityDataSerializers.COMPOUND_TAG);
    @Nullable private PortalPeek.Session observation;
    @Nullable private DrawPose newestPose;
    @Nullable private DrawPose drawnPose;
    @Nullable private DrawPose priorPose;

    /** Exact accepted position and orientation. Vanilla's relative packets round to a
     * grid and angle bytes, and the private viewport has a different native tracking cadence. */
    private record DrawPose(Vec3 feet, float yaw, float pitch, Direction normal, double rear,
                            UUID session, Vec3 surface, double stroke) {
        CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.putDouble("X", feet.x);
            tag.putDouble("Y", feet.y);
            tag.putDouble("Z", feet.z);
            tag.putFloat("Yaw", yaw);
            tag.putFloat("Pitch", pitch);
            tag.putByte("Normal", (byte)normal.get3DDataValue());
            tag.putDouble("Rear", rear);
            tag.putUUID("Observation", session);
            tag.putDouble("SurfaceX", surface.x);
            tag.putDouble("SurfaceY", surface.y);
            tag.putDouble("SurfaceZ", surface.z);
            tag.putDouble("Stroke", stroke);
            return tag;
        }

        static DrawPose read(CompoundTag tag) {
            return new DrawPose(new Vec3(tag.getDouble("X"), tag.getDouble("Y"), tag.getDouble("Z")),
                    tag.getFloat("Yaw"), tag.getFloat("Pitch"), Direction.from3DDataValue(tag.getByte("Normal")),
                    tag.getDouble("Rear"), tag.getUUID("Observation"),
                    new Vec3(tag.getDouble("SurfaceX"),tag.getDouble("SurfaceY"),tag.getDouble("SurfaceZ")), tag.getDouble("Stroke"));
        }
    }

    public PortalPeekHead(EntityType<? extends LivingEntity> type, Level level) {
        super(type, level);
        noPhysics = true;
        setNoGravity(true);
    }

    @Override protected void defineSynchedData() {
        super.defineSynchedData();
        entityData.define(OWNER, Optional.empty());
        entityData.define(NAME, "");
        entityData.define(HELMET, ItemStack.EMPTY);
        entityData.define(HAT, true);
        entityData.define(DRAW_POSE, new CompoundTag());
    }

    void follow(PortalPeek.Session session) {
        observation = session;
        ServerPlayer owner = session.player();
        entityData.set(OWNER, Optional.of(owner.getUUID()));
        entityData.set(NAME, owner.getGameProfile().getName());
        syncAppearance(owner);
        Vec3 center = session.head();
        Vec3 look = session.look();
        float yaw = (float)Math.toDegrees(Math.atan2(-look.x, look.z));
        float pitch = (float)-Math.toDegrees(Math.atan2(look.y, look.horizontalDistance()));
        moveTo(center.x, center.y - getBbHeight() / 2, center.z, yaw, pitch);
        setYHeadRot(yaw);
        setYBodyRot(yaw);
        Vec3 normal = session.exitNormal();
        double rear = PortalPeekSurface.rearExtent(owner, look, normal);
        var draw = new DrawPose(position(), yaw, pitch, Direction.getNearest(normal.x, normal.y, normal.z), rear,
                session.id(), session.surfacePoint(), session.exitStroke());
        if (!draw.equals(newestPose)) {
            newestPose = draw;
            entityData.set(DRAW_POSE, draw.save());
        }
    }

    private void syncAppearance(ServerPlayer owner) {
        ItemStack helmet = owner.getItemBySlot(EquipmentSlot.HEAD);
        if (!ItemStack.matches(helmet, entityData.get(HELMET))) entityData.set(HELMET, helmet.copy());
        entityData.set(HAT, owner.isModelPartShown(net.minecraft.world.entity.player.PlayerModelPart.HAT));
        setInvisible(owner.isInvisible());
        setGlowingTag(owner.isCurrentlyGlowing());
    }

    /** Revalidate identity at impact. A discarded head must never resolve to a later observation by the same player. */
    @Nullable public ServerPlayer liveOwner() {
        if (isRemoved() || observation == null) return null;
        ServerPlayer owner = observation.player();
        PortalPeek.Session current = PortalPeek.session(owner);
        return current != null && current.id().equals(observation.id()) && current.viewReady()
                && current.target().level() == level() && !current.target().isRemoved()
                && owner.isAlive() && !owner.isRemoved() ? owner : null;
    }

    @Nullable public UUID getOwnerId() { return entityData.get(OWNER).orElse(null); }
    public String getOwnerName() { return entityData.get(NAME); }
    @Override public net.minecraft.network.chat.Component getName() {
        String name = getOwnerName();
        return name.isEmpty() ? super.getName() : net.minecraft.network.chat.Component.literal(name);
    }
    public boolean showsHat() { return entityData.get(HAT); }
    public boolean displaysObservation(UUID id) { return drawnPose != null && drawnPose.session.equals(id); }
    public float displayedStroke(float partial) {
        return (float)Mth.lerp(partial,priorPose.stroke,drawnPose.stroke);
    }
    public Vec3 displayedSurface(float partial) { return priorPose.surface.lerp(drawnPose.surface,partial); }
    @Override public HumanoidArm getMainArm() { return HumanoidArm.RIGHT; }
    @Override public Iterable<ItemStack> getArmorSlots() { return List.of(ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY, entityData.get(HELMET)); }
    @Override public ItemStack getItemBySlot(EquipmentSlot slot) { return slot == EquipmentSlot.HEAD ? entityData.get(HELMET) : ItemStack.EMPTY; }
    @Override public void setItemSlot(EquipmentSlot slot, ItemStack stack) {}
    @Override public boolean isPushable() { return false; }
    @Override public void push(double x, double y, double z) {}
    @Override public void knockback(double strength, double x, double z) {}
    @Override public boolean isPickable() { return !isRemoved() && (level().isClientSide || liveOwner() != null); }
    @Override protected float getStandingEyeHeight(Pose pose, EntityDimensions size) { return size.height * .5F; }
    @Override public Packet<ClientGamePacketListener> getAddEntityPacket() { return NetworkHooks.getEntitySpawningPacket(this); }

    @Override public void lerpTo(double x, double y, double z, float yaw, float pitch, int steps, boolean teleport) {
        if (level().isClientSide && newestPose != null) return;
        setPos(x, y, z);
        setYRot(yaw);
        setXRot(pitch);
    }

    @Override public void lerpHeadTo(float yaw, int steps) {
        if (!level().isClientSide || newestPose == null) super.lerpHeadTo(yaw, steps);
    }

    @Override public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (!level().isClientSide || key != DRAW_POSE) return;
        CompoundTag data = entityData.get(DRAW_POSE);
        if (data.isEmpty()) return;
        newestPose = DrawPose.read(data);
        if (drawnPose == null) {
            // The first tracking sample has no predecessor. Spawn exactly where
            // the server says, even for someone who starts watching late.
            priorPose = drawnPose = newestPose;
            applyDrawPose(drawnPose);
            setOldPosAndRot();
            yHeadRotO = yHeadRot;
            yBodyRotO = yBodyRot;
        }
    }

    private void applyDrawPose(DrawPose sample) {
        setPos(sample.feet());
        setXRot(sample.pitch());
        setYRot(sample.yaw());
        setYHeadRot(sample.yaw());
        setYBodyRot(sample.yaw());
    }

    /** Correct only the nonlinear rotated hull between two authoritative samples.
     * The normal stroke and tangential position already come from the server. */
    public Vec3 interpolatedHullCorrection(float partial) {
        if (priorPose == null || drawnPose == null || drawnPose.normal != priorPose.normal) return Vec3.ZERO;
        Vec3 axis = Vec3.atLowerCornerOf(drawnPose.normal.getNormal());
        float yaw = Mth.rotLerp(partial, priorPose.yaw, drawnPose.yaw);
        float pitch = Mth.lerp(partial, priorPose.pitch, drawnPose.pitch);
        double half = PortalPeekSurface.headHalfWidth(getItemBySlot(EquipmentSlot.HEAD), showsHat());
        double hull = PortalPeekSurface.rearExtent(half, Vec3.directionFromRotation(pitch, yaw), axis);
        return axis.scale(hull - Mth.lerp(partial, priorPose.rear, drawnPose.rear));
    }

    @Override public void tick() {
        // LivingEntity.tick would create independent fire, breathing, potion and pickup behavior.
        if (level().isClientSide) {
            if (newestPose != null) {
                priorPose = drawnPose;
                drawnPose = newestPose;
                yHeadRotO = yHeadRot;
                yBodyRotO = yBodyRot;
                applyDrawPose(drawnPose);
            }
            return;
        }
        ServerPlayer owner = liveOwner();
        if (owner == null) discard();
        else syncAppearance(owner);
    }

    @Override public boolean hurt(DamageSource source, float amount) {
        ServerPlayer owner = liveOwner();
        return owner != null && PortalPeekHeads.hurtOwner(owner, source, amount);
    }

    @Override public boolean addEffect(MobEffectInstance effect, @Nullable Entity cause) {
        ServerPlayer owner = liveOwner();
        return owner != null && owner.addEffect(effect, cause);
    }

    @Override public void setSecondsOnFire(int seconds) {
        ServerPlayer owner = liveOwner();
        if (owner != null) owner.setSecondsOnFire(seconds);
    }

    @Override public int getRemainingFireTicks() {
        ServerPlayer owner = liveOwner();
        return owner == null ? super.getRemainingFireTicks() : owner.getRemainingFireTicks();
    }

    @Override public void setRemainingFireTicks(int ticks) {
        ServerPlayer owner = liveOwner();
        if (owner != null) owner.setRemainingFireTicks(ticks);
        else super.setRemainingFireTicks(ticks);
    }

    @Override public boolean isOnFire() {
        ServerPlayer owner = liveOwner();
        return owner != null ? owner.isOnFire() : super.isOnFire();
    }

    @Override public void clearFire() {
        ServerPlayer owner = liveOwner();
        if (owner != null) owner.clearFire();
        else super.clearFire();
    }

    @Override public boolean canBeSeenAsEnemy() {
        ServerPlayer owner = liveOwner();
        return owner != null && owner.canBeSeenAsEnemy();
    }

    @Override public double getVisibilityPercent(@Nullable Entity observer) {
        ServerPlayer owner = liveOwner();
        return owner == null ? 0 : owner.getVisibilityPercent(observer);
    }

    @Override @Nullable public Team getTeam() {
        ServerPlayer owner = liveOwner();
        return owner == null ? null : owner.getTeam();
    }
}
