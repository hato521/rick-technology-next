package cn.zzydd.mcmod.rick_technology.portal;

import cn.zzydd.mcmod.rick_technology.network.FacePalette;
import cn.zzydd.mcmod.rick_technology.api.PortalEndpoint;
import cn.zzydd.mcmod.rick_technology.api.PortalLifecycle;
import cn.zzydd.mcmod.rick_technology.api.RickTechnologyApi;
import cn.zzydd.mcmod.rick_technology.api.PortalLifecycle.CloseReason;
import cn.zzydd.mcmod.rick_technology.config.ServerConfig;
import cn.zzydd.mcmod.rick_technology.registry.ModSoundEvents;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

public final class PortalEntity extends Entity {
    private static final EntityDataAccessor<CompoundTag> SHOT_SETTINGS =
            SynchedEntityData.defineId(PortalEntity.class, EntityDataSerializers.COMPOUND_TAG);
    // Detached NPC presentation faces intentionally continue to use server-default timing.
    private PortalShotSettings shotSettings;
    public PortalShotSettings shotSettings() { return shotSettings; }
    public FacePalette facePalette() { return shotSettings == null ? FacePalette.AUTO : shotSettings.palette(); }
    public int baseColor() { return facePalette().base() < 0 ? style().color() : facePalette().base(); }
    void setShotSettings(PortalShotSettings settings) {
        entityData.set(SHOT_SETTINGS, settings.save());
    }

    public static final float PASSAGE_RADIUS = (float)PortalFootprint.RADIUS;
    public static final float OUTER_RADIUS = PASSAGE_RADIUS;
    // The visible overshoot is still traversable during a held close.
    private static final float CLOSE_PEAK = 1.075F;
    static final double BOUNDS_RADIUS = OUTER_RADIUS * CLOSE_PEAK;
    public static final int PHASE_OPENING = 0;
    public static final int PHASE_STABLE = 1;
    public static final int PHASE_CLOSING = 2;
    public static final int PHASE_REWINDING_CLOSE = 3;
    // The renderer's existing closing splash occupies the last part of the tap-close presentation.
    public static final float COLLAPSED_PHASE = .73F;
    private static final byte FINISHED_CLOSE = 72;
    private static final byte FINISHED_INTERRUPTION = 73;

    private static final EntityDataAccessor<Integer> STYLE =
            SynchedEntityData.defineId(PortalEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Direction> NORMAL =
            SynchedEntityData.defineId(PortalEntity.class, EntityDataSerializers.DIRECTION);
    private static final EntityDataAccessor<Integer> PHASE =
            SynchedEntityData.defineId(PortalEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> PHASE_TICKS =
            SynchedEntityData.defineId(PortalEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> TRANSMISSION_ENABLED =
            SynchedEntityData.defineId(PortalEntity.class, EntityDataSerializers.BOOLEAN);

    private static final EntityDataAccessor<Integer> OPEN_OVERRIDE =
            SynchedEntityData.defineId(PortalEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> EARLY_READY =
            SynchedEntityData.defineId(PortalEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<java.util.Optional<UUID>> RESCUE_OWNER =
            SynchedEntityData.defineId(PortalEntity.class, EntityDataSerializers.OPTIONAL_UUID);
    private static final EntityDataAccessor<Float> CLOSE_SCALE =
            SynchedEntityData.defineId(PortalEntity.class, EntityDataSerializers.FLOAT);
    // 【迁移】 LEGACY_1_0_1_MIGRATION: set only for entities saved by the previous base until their safe close completes.
    // Gate only the mover that cannot fit; arrows, crouching players and boats have different bounds.
    private static final EntityDataAccessor<CompoundTag> BODY_WALLS =
            SynchedEntityData.defineId(PortalEntity.class, EntityDataSerializers.COMPOUND_TAG);
    private final PortalBodyWalls bodyWalls = new PortalBodyWalls();
    private static final EntityDataAccessor<Boolean> HELD_CLOSE =
            SynchedEntityData.defineId(PortalEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Float> CLOSE_RADIUS =
            SynchedEntityData.defineId(PortalEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Boolean> QUIET_OPENING =
            SynchedEntityData.defineId(PortalEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<CompoundTag> APERTURE =
            SynchedEntityData.defineId(PortalEntity.class, EntityDataSerializers.COMPOUND_TAG);
    private float lastClosingFace;
    private Vec3 lastClosingCenter;
    @Nullable private PortalClosingAperture guardedPath;
    @Nullable private PortalClosingAperture.Pose protectedPeek;
    @Nullable private PortalClosingAperture.Pose previousAperture, currentAperture;
    @Nullable private PortalClosingAperture.Pose clientApertureFrom, clientApertureTo;
    @Nullable private PortalClosingAperture.Pose clientFinalPose;
    private int beforeClosePhase = PHASE_STABLE;
    private int beforeCloseTicks;
    private boolean beforeCloseEarly;
    @Nullable private CloseReason committedClose;

    // Owned by this endpoint. Actual travel uses EntityPortalData on the traveller.
    @Nullable UUID initialOverlap;
    private boolean legacyClosing;
    private boolean emergencyEntrance;
    private boolean emergencyPair;
    private boolean specialtyDisplay;
    // Temporary, non-gun passages use the caller's live contract instead of persistent Forge
    // entity tickets. Saving either endpoint would leave a public door without its contract.
    @Nullable private PersonalPassage passage;
    void attach(PersonalPassage value) {
        passage = value;
        ticketValidated = true;
        markSpecialtyDisplay();
    }
    @Nullable PersonalPassage passage() { return passage; }
    public boolean isPersonalPassage() { return passage != null; }
    @Override public boolean shouldBeSaved() { return passage == null && super.shouldBeSaved(); }
    private boolean pairSealed;
    private long pairOpeningOrder;
    private final java.util.Map<ServerPlayer, Long> floorSteps = new java.util.IdentityHashMap<>();

    void armEmergencyEntrance() {
        emergencyEntrance = true;
        entityData.set(RESCUE_OWNER, java.util.Optional.of(ownerId));
    }

    boolean isRescueEntranceFor(Entity entity) {
        return entityData.get(RESCUE_OWNER).filter(entity.getUUID()::equals).isPresent();
    }

    void markCommittedPair(long order, boolean emergency) {
        pairOpeningOrder = order;
        emergencyPair = emergency;
    }

    long pairOpeningOrder() { return pairOpeningOrder; }

    void markSpecialtyDisplay() { specialtyDisplay = true; }

    boolean usesOrdinaryCountdown() { return !specialtyDisplay; }

    boolean isEmergencyPair() { return emergencyPair; }

    boolean pairSealed() { return pairSealed; }

    void sealPairEndpoint() {
        // The transport decision changes before the old portal's animation, including both
        // exits and extension calls into tryTeleport. Later readiness refreshes cannot undo it.
        pairSealed = true;
        entityData.set(HELD_CLOSE, false);
        setTransmissionEnabled(false);
    }

    private boolean underFeet(Vec3 feet, double scale) {
        return PortalFootprint.sweep(Direction.UP, apertureCenter(0), scale, feet, feet, 0, 0, 0,
                PortalFootprint.WALL_HALF_THICKNESS + 1e-5) >= 0;
    }

    // 脚心按完整轮廓判断是否已在门内。开门时尚未展开，实际通行仍要再验当前轮廓。
    boolean coversFloor(Vec3 feet) {
        return normal() == Direction.UP && underFeet(feet, 1);
    }

    boolean standsOnFloor(Entity mover) {
        return normal() == Direction.UP && mover instanceof ServerPlayer && underFeet(mover.position(), visualScale(0));
    }

    boolean floorStep(Entity mover, Vec3 previousFeet, boolean acceptedMove) {
        if (normal() != Direction.UP || !(mover instanceof ServerPlayer p) || !p.isAlive() || !acceptsPassagePhase()) return false;
        // 门内起步的潜行者可以安全走出。只取消平移的脚步等待，保留落下、门墙与关门处理。
        if (p.isShiftKeyDown() && Math.abs(previousFeet.y - p.getY()) <= 1e-6 && underFeet(previousFeet, 1)) {
            finishFloorStep(p);
            return false;
        }
        Long seen = floorSteps.get(p);
        if (seen == null && !acceptedMove) return false;
        Vec3 feet = p.position();
        long now = level().getGameTime();
        // Track the player's foot centre. A growing face, a head turn, or an idle player's
        // bounding-box edge touching a disc cannot create a walk onto it.
        boolean stepped = acceptedMove && feet.y <= previousFeet.y + 1e-6 && feet.distanceToSqr(previousFeet) > 1e-10;
        if ((!stepped && (seen == null || now - seen > 1)) || !underFeet(feet, 1)) {
            floorSteps.remove(p);
            return false;
        }
        if (seen == null && !transmissionEnabled())
            cn.zzydd.mcmod.rick_technology.Diagnostics.debug("PORTAL_FLOOR_WAIT pair={} player={}", pairId(), p.getUUID());
        if (seen == null || seen.longValue() != now) floorSteps.put(p, now);
        return transmissionEnabled() && underFeet(feet, visualScale(0));
    }

    void finishFloorStep(Entity mover) {
        if (mover instanceof ServerPlayer p) floorSteps.remove(p);
    }

    boolean catchesStationaryOwner(Entity entity) {
        // Only a committed floor entrance can collect its owner. The other endpoint is an ordinary exit.
        return emergencyEntrance && normal() == Direction.UP && entity instanceof net.minecraft.server.level.ServerPlayer player && player.isAlive()
                && ownerId.equals(entity.getUUID()) && Math.abs(entity.getY() - getY()) <= PortalFootprint.WALL_HALF_THICKNESS
                && underFeet(entity.position(), 1);
    }

    private UUID ownerId = new UUID(0L, 0L);
    private UUID pairId = new UUID(0L, 0L);
    private UUID partnerId = new UUID(0L, 0L);
    private ResourceLocation partnerDimension = Level.OVERWORLD.location();
    private int lifetimeTicks;
    private boolean ticketHeld;
    private boolean ticketValidated;
    private boolean awaitingPartner;
    private int clientVisualPhase = -1;
    private float clientVisualTicks;
    private float clientCloseFrom, clientCloseTo;

    public PortalEntity(EntityType<? extends PortalEntity> type, Level level) {
        super(type, level);
        noPhysics = true;
        noCulling = true;
        blocksBuilding = true;
    }

    public void configure(UUID ownerId, UUID pairId, UUID partnerId, ResourceLocation partnerDimension,
                          PortalStyle style, Direction normal, Vec3 center) {
        initialOverlap = null;
        this.ownerId = ownerId;
        this.pairId = pairId;
        this.partnerId = partnerId;
        this.partnerDimension = partnerDimension;
        entityData.set(SHOT_SETTINGS, new CompoundTag());
        entityData.set(OPEN_OVERRIDE, 0);
        entityData.set(EARLY_READY, false);
        entityData.set(RESCUE_OWNER, java.util.Optional.empty());
        entityData.set(CLOSE_SCALE, 1F);
        entityData.set(HELD_CLOSE, false);
        entityData.set(CLOSE_RADIUS, -1F);
        entityData.set(QUIET_OPENING, false);
        clearAperture();
        committedClose = null;
        entityData.set(STYLE, style.ordinal());
        entityData.set(NORMAL, normal);
        entityData.set(PHASE, PHASE_OPENING);
        entityData.set(PHASE_TICKS, 0);
        entityData.set(TRANSMISSION_ENABLED, false);
        setPos(center.x, center.y, center.z);
        if (!level().isClientSide) PortalLifecycle.post(new PortalEndpoint.Configured(this));
    }

    @Override
    protected void defineSynchedData() {
        entityData.define(SHOT_SETTINGS,new CompoundTag());
        entityData.define(BODY_WALLS, new CompoundTag());
        entityData.define(OPEN_OVERRIDE, 0);
        entityData.define(EARLY_READY, false);
        entityData.define(RESCUE_OWNER, java.util.Optional.empty());
        entityData.define(CLOSE_SCALE, 1.0F);
        entityData.define(STYLE, PortalStyle.GREEN.ordinal());
        entityData.define(NORMAL, Direction.SOUTH);
        entityData.define(PHASE, PHASE_OPENING);
        entityData.define(PHASE_TICKS, 0);
        entityData.define(TRANSMISSION_ENABLED, false);
        entityData.define(HELD_CLOSE, false);
        entityData.define(CLOSE_RADIUS, -1F);
        entityData.define(QUIET_OPENING, false);
        entityData.define(APERTURE, new CompoundTag());
    }

    @Override
    public void tick() {
        super.tick();
        setDeltaMovement(Vec3.ZERO);
        if (level().isClientSide) {
            // Partial ticks wrap at this boundary. A metadata packet may arrive between two draws.
            clientApertureFrom = clientApertureTo != null ? clientApertureTo : previousAperture;
            clientApertureTo = currentAperture;
            int syncedPhase = phase();
            int syncedTicks = phaseTicks();
            if (presentationClosing()) {
                // Never seek back to a late metadata sample. A press/release changes direction
                // at the previous visible endpoint, even when the input arrives between draws.
                boolean continuing = clientVisualPhase == PHASE_CLOSING || clientVisualPhase == PHASE_REWINDING_CLOSE;
                int direction = syncedPhase == PHASE_REWINDING_CLOSE ? -1 : 1;
                clientCloseFrom = continuing ? clientCloseTo : Math.max(0, syncedTicks - direction);
                float error = (syncedTicks - clientCloseFrom) * direction;
                float step = Mth.clamp(error, 0F, 1.5F);
                clientCloseTo = Mth.clamp(clientCloseFrom + direction * step, 0, closingDuration());
                if (entityData.get(CLOSE_RADIUS) >= 0 && currentAperture == null) {
                    int duration = closingDuration();
                    if (clientApertureFrom == null)
                        clientApertureFrom = new PortalClosingAperture.Pose(position(), heldScale(clientCloseFrom / duration));
                    clientApertureTo = new PortalClosingAperture.Pose(position(), heldScale(clientCloseTo / duration));
                }
                clientVisualPhase = syncedPhase;
            } else if (clientVisualPhase != syncedPhase) {
                clientVisualPhase = syncedPhase;
                clientVisualTicks = Math.max(0, syncedTicks);
            } else {
                clientVisualTicks++;
            }
        }
        // Server-side lifecycle is NOT driven from the entity tick: on 1.20.1 an
        // endpoint sitting in an extreme chunk that is not fully loaded is never
        // entity-ticked, which would freeze the portal in its OPENING phase
        // (invisible + transmission disabled => wall). PortalPairService.tickPortals
        // drives the lifecycle once per server tick instead.
    }

    /** Server-side lifecycle, driven once per server tick by {@link PortalPairService#tickPortals}. */
    public void tickServerLifecycle() {
        if (level().isClientSide || isRemoved()) return;
        // Forge 1.20.1 has no TicketController; persistent ForgeChunkManager
        // tickets are re-validated on the first live server tick after a
        // dimension/world reload, replacing the saved entries with the exact
        // footprint this portal currently needs.
        if (!ticketValidated) {
            if (phase() == PHASE_CLOSING && committedClose == null && !holdsExternalClosingTicket()) ticketValidated = true;
            else acquireChunkTickets();
        }
        int phase = phase();
        int phaseTicks = phaseTicks();
        if (phase == PHASE_CLOSING && phaseTicks < closingDuration()) {
            float visible = visualScale(0);
            if (visible > 0) {
                lastClosingFace = visible;
                lastClosingCenter = apertureCenter(0);
            }
        }
        if (phase != PHASE_STABLE || entityData.get(EARLY_READY)) {
            phaseTicks = tickAperture(phase, phaseTicks);
            entityData.set(PHASE_TICKS, phaseTicks);
        }
        if (!awaitingPartner) lifetimeTicks++;

        if (passage == null && (phase != PHASE_CLOSING || entityData.get(HELD_CLOSE)) && !awaitingPartner
                && lifetimeTicks >= lifetimeLimit()) {
            PortalPairService.beginClosing(this, null, cn.zzydd.mcmod.rick_technology.api.PortalLifecycle.CloseReason.EXPIRED);
        } else if (phase == PHASE_REWINDING_CLOSE && phaseTicks <= 0) {
            restoreBeforeClose();
        } else if ((phase == PHASE_OPENING || entityData.get(EARLY_READY)) && phaseTicks >= presentationOpeningTicks()) {
            entityData.set(EARLY_READY, false);
            entityData.set(PHASE, PHASE_STABLE);
            entityData.set(PHASE_TICKS, 0);
            entityData.set(QUIET_OPENING, false);
        } else if (phase == PHASE_CLOSING && closedAnimation() && !PortalPairService.settlesClosure(this)) {
            discard();
        }
        // 1.20.1: refresh from BOTH ends. The 1.21.1 original only refreshed from
        // the smaller-UUID endpoint, but on 1.20.1 an endpoint sitting in a not
        // yet loaded extreme chunk (section key beyond the 2^21 seam) is never
        // entity-ticked, so a pair whose refresh side is that endpoint would stay
        // transmission-disabled forever (an impenetrable wall). refreshTransmissionState
        // is idempotent and computes the same value on both sides.
        long gameTime = level().getGameTime();
        if (gameTime % 5 == 0) {
            bodyWalls.prune(this, gameTime);
            // floorStep accepts one tick between contacts. Retire older entries here, including
            // travellers who left this door without triggering another local movement check.
            if (!floorSteps.isEmpty()) {
                var it=floorSteps.values().iterator();
                while(it.hasNext()) if(gameTime-it.next()>1) it.remove();
            }
        }
        if (acceptsPassagePhase() && !awaitingPartner && gameTime % 5 == 0) {
            PortalPairService.refreshTransmissionState(this);
        }
        if (initialOverlap != null) InitialOverlap.afterMovement(this, initialOverlap);
    }

    /** A direct, single-end cleanup cannot authorize a paired cut. */
    public void beginClosing(@Nullable LivingEntity closer) {
        beginClosing(closer, false);
    }

    private int lifetimeLimit() {
        return shotSettings == null ? ServerConfig.maxPortalOpenTicks() : shotSettings.lifetimeTicks();
    }

    // A cold entrance has no expiry until its real destination exists and the lifetime clock starts.
    int remainingLifetime() {
        return awaitingPartner || isRemoved() || !acceptsPassagePhase() ? 0
                : Math.max(0, lifetimeLimit() - lifetimeTicks);
    }

    public boolean fullyFormed() {
        return !legacyClosing && (phase() == PHASE_REWINDING_CLOSE
                ? beforeClosePhase == PHASE_STABLE && !beforeCloseEarly
                : phase() == PHASE_STABLE && !entityData.get(EARLY_READY));
    }

    public boolean legacyClosing() { return legacyClosing; }

    public void beginClosing(@Nullable LivingEntity closer, boolean pairedSeverance) {
        if (phase() == PHASE_CLOSING || isRemoved()) return;
        if (startClosingAnimation(false)) playCloseSound();
        if (!holdsExternalClosingTicket()) releaseTicket();
    }

    private boolean holdsExternalClosingTicket() {
        return !legacyClosing && style() == PortalStyle.YELLOW
                && RickTechnologyApi.isExternalDimension(level().dimension().location());
    }

    boolean closedAnimation() { return phase() == PHASE_CLOSING && phaseTicks() >= visibleClosingTicks(); }

    private int visibleClosingTicks() {
        int duration = closingDuration();
        if (entityData.get(CLOSE_RADIUS) >= 0) return duration;
        float from = interruptedOpeningMarker();
        if (from >= 1F) return Mth.ceil(duration * COLLAPSED_PHASE);
        int opening = openingDuration();
        float impact = (float)Math.max(1, Math.round(.31F * opening)) / opening;
        return Math.max(1, Mth.ceil(duration * (from <= impact ? 0F : 1F - impact / from)));
    }

    void commitClosing(CloseReason reason) { committedClose = reason; }

    @Nullable CloseReason committedClose() { return committedClose; }

    void settledCloseSplash() {
        // A released hold has no terminal event. Destroying the real endpoints and refunding
        // their receipt never waits for this purely local tail.
        if (!legacyClosing)
            level().broadcastEntityEvent(this, interruptedOpeningMarker() >= 1F ? FINISHED_CLOSE : FINISHED_INTERRUPTION);
    }

    @Override public void handleEntityEvent(byte event) {
        if ((event == FINISHED_CLOSE || event == FINISHED_INTERRUPTION) && level().isClientSide) {
            cn.zzydd.mcmod.rick_technology.client.render.PortalCloseSplash.start(this,
                    event == FINISHED_INTERRUPTION ? 0 : Math.max(1, Math.round(closingDuration() * (1F - COLLAPSED_PHASE))));
        } else super.handleEntityEvent(event);
    }

    public boolean hasClosingPassage() {
        return phase() == PHASE_CLOSING && entityData.get(HELD_CLOSE) && !closedAnimation();
    }

    void protectPeekAperture(@Nullable PortalClosingAperture.Pose aperture) { protectedPeek = aperture; }

    boolean acceptsPassagePhase() { return phase() != PHASE_CLOSING || hasClosingPassage(); }

    boolean startClosingAnimation(boolean held) {
        if (phase() == PHASE_CLOSING || isRemoved()) return false;
        if (phase() == PHASE_REWINDING_CLOSE) {
            // Re-pressing, or a passive close taking over, uses the same curve and cursor.
            lastClosingFace = visualScale(0);
            lastClosingCenter = apertureCenter(0);
            entityData.set(HELD_CLOSE, held);
            if (!held) setTransmissionEnabled(false);
            entityData.set(PHASE, PHASE_CLOSING);
            return false;
        }
        float progress = presentationProgress(0);
        beforeClosePhase = phase();
        beforeCloseTicks = phaseTicks();
        beforeCloseEarly = entityData.get(EARLY_READY);
        lastClosingFace = visualScale(0);
        lastClosingCenter = apertureCenter(0);
        clearAperture();
        entityData.set(CLOSE_RADIUS, held ? lastClosingFace : -1F);
        // Preserve the invertible phase marker even when the spring has two instants with one radius.
        entityData.set(CLOSE_SCALE, progress * progress * (3 - 2 * progress));
        entityData.set(EARLY_READY, false);
        entityData.set(HELD_CLOSE, held);
        if (!held) setTransmissionEnabled(false);
        entityData.set(PHASE, PHASE_CLOSING);
        entityData.set(PHASE_TICKS, 0);
        return true;
    }

    void playCloseSound() {
        level().playSound(null, blockPosition(), ModSoundEvents.PORTAL_CLOSE.get(),
                SoundSource.BLOCKS, 1.0F, 1.0F);
    }

    void reopenFromHold() {
        if (phase() != PHASE_CLOSING || !entityData.get(HELD_CLOSE) || isRemoved()) return;
        entityData.set(HELD_CLOSE, false);
        if (phaseTicks() == 0) restoreBeforeClose();
        else entityData.set(PHASE, PHASE_REWINDING_CLOSE);
    }

    private void restoreBeforeClose() {
        // An endpoint whose first opening was interrupted continues at that exact tick.
        // The original muzzle event has already fired and the resumed face stays quiet.
        entityData.set(QUIET_OPENING, beforeClosePhase == PHASE_OPENING || beforeCloseEarly);
        entityData.set(EARLY_READY, beforeCloseEarly);
        entityData.set(CLOSE_RADIUS, -1F);
        entityData.set(PHASE, beforeClosePhase);
        entityData.set(PHASE_TICKS, beforeCloseTicks);
        clearAperture();
    }

    private int tickAperture(int phase, int tick) {
        if (phase == PHASE_REWINDING_CLOSE) {
            int earlier = Math.max(0, tick - 1);
            if (guardedPath != null) applyAperture(guardedPath.at(tick), guardedPath.at(earlier));
            return earlier;
        }
        if (phase != PHASE_CLOSING) return tick + 1;
        if (tick >= visibleClosingTicks()) return visibleClosingTicks();
        var guard = hasClosingPassage() ? protectedPeek : null;
        if (guardedPath == null && guard != null)
            guardedPath = closingAperture();
        if (guardedPath == null) return tick + 1;
        var previous = guardedPath.at(tick);
        var step = guardedPath.advance(tick, guard);
        applyAperture(previous, step.pose());
        return step.tick();
    }

    private PortalClosingAperture closingAperture() {
        int duration = closingDuration();
        return new PortalClosingAperture(position(), entityData.get(CLOSE_RADIUS), duration,
                tick -> heldScale((float)tick / duration));
    }

    private void applyAperture(PortalClosingAperture.Pose previous, PortalClosingAperture.Pose current) {
        if (previous.equals(previousAperture) && current.equals(currentAperture)) return;
        var data = new CompoundTag();
        data.put("Before", previous.save());
        data.put("Now", current.save());
        entityData.set(APERTURE, data);
    }

    private void clearAperture() {
        guardedPath = null;
        protectedPeek = null;
        entityData.set(APERTURE, new CompoundTag());
    }

    @Nullable private PortalClosingAperture.Pose aperturePose(float partialTick) {
        if (!level().isClientSide) return currentAperture;
        if (isRemoved() && clientFinalPose != null)
            return new PortalClosingAperture.Pose(clientFinalPose.center(), clientFinalPose.scale() * (1F - partialTick));
        if (clientApertureFrom == null) return previousAperture;
        var to = clientApertureTo;
        // The final rewind sample and the restored phase can arrive in the same update.
        if (to == null) to = new PortalClosingAperture.Pose(position(), phaseScale(partialTick));
        return clientApertureFrom.lerp(to, partialTick);
    }

    /** The server removes the endpoint immediately. A tracking client still has its last
     * interpolation interval on screen; finish that interval before displaying the splash. */
    public float captureCloseTail(float partialTick) {
        clientFinalPose = new PortalClosingAperture.Pose(apertureCenter(partialTick), visualScale(partialTick));
        return clientFinalPose.scale() <= 0 ? 0
                : Math.max(1, visibleClosingTicks() - closingDuration() * presentationProgress(partialTick));
    }

    public Vec3 apertureCenter(float partialTick) {
        var aperture = aperturePose(partialTick);
        return aperture == null ? position() : aperture.center();
    }

    boolean usesShapedClose() { return currentAperture != null; }

    // The final visible aperture can be offset by peek protection. Settlement reads both
    // values before discard, never the collapsed animation's zero-radius center.
    float lastClosingFace() { return lastClosingFace; }
    Vec3 lastClosingCenter() { return lastClosingCenter; }

    private boolean intersectsPassageCircle(AABB box) {
        return PortalFootprint.intersects(normal(), apertureCenter(0), visualScale(0), box, 0.12);
    }

    public boolean blocksEntities() {
        return !transmissionEnabled() && !isRemoved() && (phase() != PHASE_CLOSING || visualScale(0) > 0);
    }

    public boolean blocksMovement(Entity mover) {
        return blocksEntities() || (acceptsPassagePhase() && !isRemoved()
                && entityData.get(BODY_WALLS).contains(mover.getStringUUID()));
    }

    void updateBodyWall(Entity mover) { bodyWalls.inspect(this, mover); }
    void rejectMovement(Entity mover, boolean policy) { bodyWalls.deny(this, mover, policy); }
    void publishBodyWall(UUID mover, boolean blocked) {
        CompoundTag current = entityData.get(BODY_WALLS);
        String key = mover.toString();
        if (current.contains(key) == blocked) return;
        CompoundTag changed = current.copy();
        if (blocked) changed.putBoolean(key, true); else changed.remove(key);
        entityData.set(BODY_WALLS, changed);
    }

    public double signedPlaneDistance(Vec3 point) {
        return point.subtract(position()).dot(Vec3.atLowerCornerOf(normal().getNormal()));
    }

    public boolean crossedPassage(Entity entity) {
        return crossedPassage(entity, previousTickCenter(entity));
    }

    static Vec3 previousTickCenter(Entity entity) {
        return entity.getBoundingBox().getCenter().add(entity.xo - entity.getX(),
                entity.yo - entity.getY(), entity.zo - entity.getZ());
    }

    boolean crossedPassage(Entity entity, Vec3 from) {
        AABB box = entity.getBoundingBox();
        Vec3 to = box.getCenter();
        if (from.distanceToSqr(to) < 1e-12) return false;
        double before = signedPlaneDistance(from), after = signedPlaneDistance(to);
        // Movement parallel to an already overlapped face (or away from it) is not an entry.
        // A head rising through the lower rim is an entry when the body already straddles the plane.
        if (Math.abs(before - after) <= 1e-6) {
            // A vertical motion of the head or feet can enter the rim of a wall portal.
            // Level walking onto an upward face is handled by floorStep, including cold openings.
            double rise = to.y - from.y;
            if (normal().getAxis() == Direction.Axis.Y || Math.abs(rise) <= 1e-6) return false;
            AABB startBox = box.move(from.subtract(to));
            double scale = visualScale(0);
            Vec3 aperture = apertureCenter(0);
            if (PortalFootprint.intersects(normal(), aperture, scale, startBox, 0)
                    || !PortalFootprint.intersects(normal(), aperture, scale, startBox.move(0, rise, 0), 0)
                    || !PortalFootprint.intersects(normal(), aperture, scale, box, 0)) return false;
        } else if (before * (after - before) > 0) return false;
        return sweepPassage(from, to, box.getXsize() * .5, box.getYsize() * .5, box.getZsize() * .5) >= 0;
    }

    /** Ray queries use zero half sizes; projectiles use their own AABB. World reads are unnecessary. */
    public double sweepPassage(Vec3 from, Vec3 to, double halfX, double halfY, double halfZ) {
        return PortalFootprint.sweep(normal(), apertureCenter(0), visualScale(0), from, to, halfX, halfY, halfZ, 0);
    }

    public boolean intersectsPassage(Entity entity) {
        return apertureBounds(apertureCenter(0), visualScale(0)).intersects(entity.getBoundingBox())
                && intersectsPassageCircle(entity.getBoundingBox());
    }

    AABB apertureBounds(Vec3 center, float scale) {
        double width = PortalFootprint.QUAD_RADIUS * scale;
        return switch (normal().getAxis()) {
            case X -> new AABB(center, center).inflate(.12, width, width);
            case Y -> new AABB(center, center).inflate(width, .12, width);
            case Z -> new AABB(center, center).inflate(width, width, .12);
        };
    }

    /**
     * Import an extension's saved guard before this endpoint joins its level. Its target may
     * load later. Never replace native save data or grant a new guard on a live portal.
     */
    public boolean restoreInitialOverlap(UUID selected) {
        if (!(level() instanceof ServerLevel) || isAddedToWorld() || initialOverlap != null
                || legacyClosing || pairSealed || pairOpeningOrder == 0) return false;
        initialOverlap = java.util.Objects.requireNonNull(selected);
        return true;
    }

    public boolean holdsExitLock(Entity entity) {
        AABB box = entity.getBoundingBox();
        Vec3 center = box.getCenter();
        double normalExtent = switch (normal().getAxis()) {
            case X -> box.getXsize() * 0.5;
            case Y -> box.getYsize() * 0.5;
            case Z -> box.getZsize() * 0.5;
        };
        if (Math.abs(signedPlaneDistance(center)) > normalExtent + 0.75) return false;

        double first;
        double second;
        switch (normal().getAxis()) {
            case X -> {
                first = center.y - getY();
                second = center.z - getZ();
            }
            case Y -> {
                first = center.x - getX();
                second = center.z - getZ();
            }
            case Z -> {
                first = center.x - getX();
                second = center.y - getY();
            }
            default -> throw new IllegalStateException("Unexpected portal axis");
        }
        double radialAllowance = Math.min(0.45, entity.getBbWidth() * 0.5);
        double radius = BOUNDS_RADIUS + radialAllowance;
        return first * first + second * second <= radius * radius;
    }

    public void resolveRigidCollision(Entity entity) {
        resolveRigidCollision(entity, previousTickCenter(entity));
    }

    void resolveRigidCollision(Entity entity, Vec3 previous) {
        if (!acceptsPassagePhase() || isRemoved()) return;
        AABB box = entity.getBoundingBox();
        if (!intersectsPassageCircle(box)
                && sweepPassage(previous, box.getCenter(), box.getXsize()*.5, box.getYsize()*.5, box.getZsize()*.5) < 0) return;
        Vec3 axis = Vec3.atLowerCornerOf(normal().getNormal());
        double before = signedPlaneDistance(previous);
        double extent = normal().getAxis().choose(box.getXsize(), box.getYsize(), box.getZsize()) * .5;
        double now = signedPlaneDistance(box.getCenter());
        double face = extent + PortalFootprint.WALL_HALF_THICKNESS;
        double side = Math.copySign(1, before);
        // Vanilla clips both client and server to the exact wall surface. A stationary contact
        // and an entity leaving an overlapping wall need no correction packet.
        if (now * side >= Math.min(Math.abs(before), face) - 1e-6) return;
        double shift = side * face - now;
        Vec3 corrected = entity.position().add(axis.scale(shift));
        if (entity instanceof ServerPlayer player) {
            player.connection.teleport(corrected.x, corrected.y, corrected.z, player.getYRot(), player.getXRot());
        } else entity.setPos(corrected.x, corrected.y, corrected.z);
        Vec3 velocity = entity.getDeltaMovement();
        entity.setDeltaMovement(velocity.subtract(axis.scale(velocity.dot(axis))));
        if (axis.y * shift > 0) entity.fallDistance = 0;
    }

    /** Server-selected duration, synchronized to each observer. Zero retains the native opening speed. */
    public void openingOverride(int ticks) {
        if (phase() == PHASE_OPENING || phase() == PHASE_REWINDING_CLOSE && beforeClosePhase == PHASE_OPENING)
            entityData.set(OPEN_OVERRIDE, Mth.clamp(ticks, 0, 200));
    }

    public boolean enableDuringOpening() {
        if (level().isClientSide || isRemoved() || phase() != PHASE_OPENING) return false;
        entityData.set(EARLY_READY, true);
        entityData.set(PHASE, PHASE_STABLE);
        return true;
    }

    private int openingDuration() {
        int nativeTicks = shotSettings == null ? ServerConfig.portalOpenTicks() : shotSettings.openTicks();
        int override = entityData.get(OPEN_OVERRIDE);
        return override == 0 ? nativeTicks : Math.min(nativeTicks, override);
    }

    private int closingDuration() {
        int duration = shotSettings == null ? ServerConfig.portalCloseTicks() : shotSettings.closeTicks();
        float radius = entityData.get(CLOSE_RADIUS);
        if (radius >= 0) return Math.max(1, Math.round(duration * Math.min(1, radius)));
        float from = interruptedOpeningProgress();
        return Math.max(1, Math.round(duration * (from >= 1F ? 1F : openingScale(from, openingDuration()))));
    }

    /** Sets only the phase of a detached client-side visual used for an actor's performance door. */
    public void setPresentationPhase(int phase, int ticks, float closeScale) {
        if (!level().isClientSide || isAddedToWorld()) throw new IllegalStateException("Expected a detached client visual");
        entityData.set(CLOSE_SCALE, Mth.clamp(closeScale, 0, 1));
        entityData.set(PHASE, phase);
        entityData.set(PHASE_TICKS, ticks);
    }

    public float visualScale(float partialTick) {
        var aperture = aperturePose(partialTick);
        return aperture == null ? phaseScale(partialTick) : aperture.scale();
    }

    private float phaseScale(float partialTick) {
        float progress = presentationProgress(partialTick);
        if (presentationOpening()) return openingScale(progress, openingDuration());
        if (presentationClosing()) {
            float radius = entityData.get(CLOSE_RADIUS);
            if (radius >= 0) {
                return heldScale(progress);
            }
            float from = interruptedOpeningProgress();
            return from < 1F ? openingScale(from * (1F - progress), openingDuration()) : closingScale(progress);
        }
        return 1;
    }

    private float heldScale(float progress) {
        float radius = entityData.get(CLOSE_RADIUS);
        if (progress <= 0) return radius;
        if (progress >= 1) return 0;
        float from = interruptedOpeningMarker();
        if (from >= 1F) return radius * closingScale(progress * COLLAPSED_PHASE);
        // When interrupted during opening, only the visible part can be rewound:
        // the original muzzle flight is not a second period of invisible passage.
        int duration = openingDuration();
        float impact = Math.min(from, (float)Math.max(1, Math.round(.31F * duration)) / duration);
        return openingScale(Mth.lerp(progress, from, impact), duration);
    }

    private static float openingScale(float phase, int duration) {
        // PortalVisuals.fired includes muzzle flight in the configured opening window.
        int flight = Math.max(1, Math.round(.31F * duration));
        int remaining = duration - flight;
        if (remaining <= 0) return phase >= 1F ? 1F : 0F;
        float x = Mth.clamp((phase*duration-flight)/remaining,0F,1F);
        // Spend short budgets on the visible expansion; add the spring back
        // continuously as more post-impact ticks become available.
        float spring = (float)Mth.smoothstep(Mth.clamp((remaining-2F)/8F,0F,1F));
        float peakTime = 1F-.40F*spring;
        float peak = 1F+.058F*spring;
        if (x <= peakTime) {
            float u=x/peakTime;
            u+=.22F*u*(1F-u);
            return peak*u*u*(3F-2F*u);
        }
        float settle=(x-peakTime)/(1F-peakTime);
        float trough=1F-.009F*spring;
        if (settle < .55F)
            return Mth.lerp((float)Mth.smoothstep(settle/.55F),peak,trough);
        return Mth.lerp((float)Mth.smoothstep((settle-.55F)/.45F),trough,1F);
    }

    private static float closingScale(float phase) {
        if (phase < .235F) return 1F + .075F * (float)Mth.smoothstep(phase/.235F);
        float x = Mth.clamp((phase-.235F)/(COLLAPSED_PHASE-.235F),0F,1F);
        return CLOSE_PEAK*(1F-x*x*x);
    }

    /** These timings also drive the detached client face used by the addon's ResidentDoor. */
    public boolean presentationOpening() {
        return phase() == PHASE_OPENING || entityData.get(EARLY_READY);
    }

    public boolean openingAccents() { return !entityData.get(QUIET_OPENING); }

    public boolean closingAccents() {
        // Detached NPC performance doors have no server settlement and keep their original tail.
        return !isAddedToWorld() && !isRemoved() && entityData.get(CLOSE_RADIUS) < 0 && currentAperture == null;
    }

    public boolean presentationClosing() {
        return phase() == PHASE_CLOSING || phase() == PHASE_REWINDING_CLOSE;
    }

    public int presentationOpeningTicks() { return openingDuration(); }

    /** Recover the opening phase captured on interruption, including an overshoot's return leg. */
    public float interruptedOpeningProgress() {
        if (entityData.get(CLOSE_RADIUS) >= 0) return 1F;
        return interruptedOpeningMarker();
    }

    private float interruptedOpeningMarker() {
        float scale = entityData.get(CLOSE_SCALE);
        if (scale >= 1F) return 1F;
        // The saved monotone marker encodes the opening phase; the spring itself cannot be inverted.
        return .5F - (float)Math.sin(Math.asin(1.0 - 2.0 * scale) / 3.0);
    }

    public float presentationProgress(float partialTick) {
        if (level().isClientSide && isAddedToWorld() && presentationClosing()) {
            boolean started = clientVisualPhase == PHASE_CLOSING || clientVisualPhase == PHASE_REWINDING_CLOSE;
            return Mth.clamp((started ? Mth.lerp(partialTick, clientCloseFrom, clientCloseTo) : phaseTicks())
                    / closingDuration(), 0, 1);
        }
        float cursor = level().isClientSide && clientVisualPhase == phase() ? clientVisualTicks : phaseTicks();
        float ticks = cursor + (phase() == PHASE_REWINDING_CLOSE ? -partialTick : partialTick);
        if (presentationOpening()) return Mth.clamp(ticks / presentationOpeningTicks(), 0, 1);
        if (presentationClosing()) return Mth.clamp(ticks / closingDuration(), 0, 1);
        return 1;
    }

    public PortalStyle style() {
        return PortalStyle.byId(entityData.get(STYLE));
    }

    public Direction normal() {
        return entityData.get(NORMAL);
    }

    public int phase() {
        return entityData.get(PHASE);
    }

    public int phaseTicks() {
        return entityData.get(PHASE_TICKS);
    }

    public boolean transmissionEnabled() {
        return !pairSealed && entityData.get(TRANSMISSION_ENABLED);
    }

    public void setAwaitingPartner(boolean awaitingPartner) {
        this.awaitingPartner = awaitingPartner;
        if (!awaitingPartner) lifetimeTicks = 0;
    }

    /**
     * Links the other endpoint after it has been created by a deferred background
     * preparation (external-save mounting or remote chunk generation).
     */
    public void setPartner(UUID partnerId, ResourceLocation partnerDimension) {
        this.partnerId = partnerId;
        this.partnerDimension = partnerDimension;
    }

    public void setTransmissionEnabled(boolean enabled) {
        // The last write guard also covers direct callers and a refresh after a cancelled hold.
        entityData.set(TRANSMISSION_ENABLED, enabled && !pairSealed && !RickTechnologyApi.transmissionVetoed(this));
    }

    public UUID ownerId() {
        return ownerId;
    }

    public UUID pairId() {
        return pairId;
    }

    public UUID partnerId() {
        return partnerId;
    }

    public ResourceLocation partnerDimension() {
        return partnerDimension;
    }

    public boolean acquireChunkTickets() {
        if (!(level() instanceof ServerLevel serverLevel) || isRemoved()) return false;
        Set<ChunkPos> chunks = ticketChunks();
        PortalTicketLedger ledger = PortalTicketLedger.get(serverLevel);
        ledger.add(getUUID());

        // Removing first makes this operation idempotent and repairs a stale
        // persisted ticket instead of mistaking "already present" for failure.
        for (ChunkPos chunk : chunks) {
            ModChunkTickets.forceChunk(serverLevel, this, chunk.x, chunk.z, false);
        }

        Set<ChunkPos> acquired = new LinkedHashSet<>();
        for (ChunkPos chunk : chunks) {
            if (!ModChunkTickets.forceChunk(serverLevel, this, chunk.x, chunk.z, true)) {
                for (ChunkPos rollback : acquired) {
                    ModChunkTickets.forceChunk(serverLevel, this, rollback.x, rollback.z, false);
                }
                ticketHeld = false;
                ticketValidated = true;
                ledger.remove(getUUID());
                return false;
            }
            acquired.add(chunk);
        }
        ticketHeld = true;
        ticketValidated = true;
        return true;
    }

    @Override
    protected AABB makeBoundingBox() {
        return boundsAt(position(), normal());
    }

    private static AABB boundsAt(Vec3 center, Direction normal) {
        double radius = BOUNDS_RADIUS;
        double thickness = 0.12;
        return switch (normal.getAxis()) {
            case X -> new AABB(center.x - thickness, center.y - radius, center.z - radius,
                    center.x + thickness, center.y + radius, center.z + radius);
            case Y -> new AABB(center.x - radius, center.y - thickness, center.z - radius,
                    center.x + radius, center.y + thickness, center.z + radius);
            case Z -> new AABB(center.x - radius, center.y - radius, center.z - thickness,
                    center.x + radius, center.y + radius, center.z + thickness);
        };
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (key == APERTURE) {
            CompoundTag data = entityData.get(APERTURE);
            previousAperture = data.isEmpty() ? null : PortalClosingAperture.Pose.read(data.getCompound("Before"));
            currentAperture = data.isEmpty() ? null : PortalClosingAperture.Pose.read(data.getCompound("Now"));
        }
        if (key == SHOT_SETTINGS) {
            CompoundTag data = entityData.get(SHOT_SETTINGS);
            shotSettings = data.isEmpty() ? null : PortalShotSettings.read(data);
        }
        if (NORMAL.equals(key)) setBoundingBox(makeBoundingBox());
    }

    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    public boolean canBeCollidedWith() {
        // Vanilla entity collisions use the enclosing rectangle, including all four transparent corners.
        return false;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public void remove(RemovalReason reason) {
        // Extension invalidation needs the original close phase and any still-indexed partner.
        if (!level().isClientSide && !isRemoved()) PortalLifecycle.post(new PortalEndpoint.Removing(this, reason));
        if (!level().isClientSide && reason.shouldDestroy()) {
            PortalPairService.destroying(this);
            releaseTicket();
        }
        super.remove(reason);
        // A discarded endpoint can already be outside vanilla tracking. Retire its actual
        // index entry here as well as in the normal unload callback; removal is idempotent.
        if (!level().isClientSide && reason.shouldDestroy()) PortalPairService.unregister(this);
    }

    @Override
    public void onAddedToWorld() {
        super.onAddedToWorld();
        if (level() instanceof ServerLevel serverLevel) {
            ModChunkTickets.confirmPortalLoaded(serverLevel, getUUID());
            if (legacyClosing) {
                // 【迁移】 LEGACY_1_0_1_MIGRATION: unbind tickets even for an old endpoint already closing.
                releaseTicket();
                if (phase() != PHASE_CLOSING) beginClosing(null, false);
            }
            PortalPairService.registerLoaded(this);
        }
    }

    @Override
    public void onRemovedFromWorld() {
        if (!level().isClientSide) PortalPairService.unregister(this);
        super.onRemovedFromWorld();
    }

    public void releaseTicket() {
        if (passage != null) return; // PersonalPassage owns the bounded region tickets for both sides.
        if (!(level() instanceof ServerLevel serverLevel)) return;
        if (ticketHeld) {
            for (ChunkPos chunk : ticketChunks()) {
                ModChunkTickets.forceChunk(serverLevel, this, chunk.x, chunk.z, false);
            }
        }
        PortalTicketLedger.get(serverLevel).remove(getUUID());
        ticketHeld = false;
        ticketValidated = true;
    }

    private Set<ChunkPos> ticketChunks() {
        return ticketChunks(getBoundingBox());
    }

    static boolean sameTicketChunks(PortalPlacementService.Placement a, PortalPlacementService.Placement b) {
        return ticketChunks(boundsAt(a.center(), a.normal())).equals(ticketChunks(boundsAt(b.center(), b.normal())));
    }

    private static Set<ChunkPos> ticketChunks(AABB bounds) {
        // Keep every chunk touched by the visible portal and its immediate exit
        // clearance loaded. Usually this is one chunk, or four at a border.
        AABB area = bounds.inflate(0.75, 0.0, 0.75);
        int minX = Mth.floor(area.minX) >> 4;
        int maxX = Mth.floor(area.maxX) >> 4;
        int minZ = Mth.floor(area.minZ) >> 4;
        int maxZ = Mth.floor(area.maxZ) >> 4;
        Set<ChunkPos> chunks = new LinkedHashSet<>();
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) chunks.add(new ChunkPos(x, z));
        }
        return chunks;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        // 【迁移】 LEGACY_1_0_1_MIGRATION: never resurrect the ledger or transmission permission of an old door.
        legacyClosing = !tag.contains("PortalFormat") || tag.getBoolean("LegacySafeClose");
        emergencyEntrance = !legacyClosing && tag.getBoolean("EmergencyEntrance");
        int override = tag.contains("OpeningOverride", net.minecraft.nbt.Tag.TAG_INT) ? tag.getInt("OpeningOverride") : 0;
        entityData.set(OPEN_OVERRIDE, override >= 1 && override <= 200 ? override : 0);
        entityData.set(EARLY_READY, !legacyClosing && tag.getInt("Phase") == PHASE_STABLE && tag.getBoolean("EarlyReady"));
        entityData.set(CLOSE_SCALE, tag.contains("CloseStartScale") ? Mth.clamp(tag.getFloat("CloseStartScale"), 0, 1) : 1F);
        entityData.set(CLOSE_RADIUS, tag.contains("CloseRadius") ? Mth.clamp(tag.getFloat("CloseRadius"), 0, 1.1F) : -1F);
        entityData.set(QUIET_OPENING, tag.getBoolean("QuietOpening"));
        // A pre-beta2 door retains its saved green colors and inherits the current server times once.
        setShotSettings(PortalShotSettings.read(tag.contains("ShotSettings") ? tag.getCompound("ShotSettings") : tag));
        if (tag.hasUUID("Owner")) ownerId = tag.getUUID("Owner");
        if (emergencyEntrance) entityData.set(RESCUE_OWNER, java.util.Optional.of(ownerId));
        if (tag.hasUUID("Pair")) pairId = tag.getUUID("Pair");
        if (tag.hasUUID("Partner")) partnerId = tag.getUUID("Partner");
        ResourceLocation parsed = ResourceLocation.tryParse(tag.getString("PartnerDimension"));
        if (parsed != null) partnerDimension = parsed;
        entityData.set(STYLE, Mth.clamp(tag.getInt("Style"), 0, PortalStyle.values().length - 1));
        entityData.set(NORMAL, Direction.from3DDataValue(tag.getInt("Normal")));
        entityData.set(PHASE, Mth.clamp(tag.getInt("Phase"), PHASE_OPENING, PHASE_REWINDING_CLOSE));
        entityData.set(PHASE_TICKS, Math.max(0, tag.getInt("PhaseTicks")));
        if (phase() == PHASE_REWINDING_CLOSE) {
            beforeClosePhase = Mth.clamp(tag.getInt("BeforeClosePhase"), PHASE_OPENING, PHASE_STABLE);
            beforeCloseTicks = Mth.clamp(tag.getInt("BeforeCloseTicks"), 0, openingDuration());
            beforeCloseEarly = beforeClosePhase == PHASE_STABLE && tag.getBoolean("BeforeCloseEarly");
        } else if (!legacyClosing && phase() == PHASE_OPENING && tag.contains("ReopenRadius")) {
            restoreTrialOpening(tag.getFloat("ReopenRadius"));
        }
        if (presentationClosing() && entityData.get(CLOSE_RADIUS) >= 0 && tag.contains("CloseAperture")) {
            guardedPath = closingAperture();
            guardedPath.load(tag.getCompound("CloseAperture"));
            var pose = guardedPath.at(phaseTicks());
            applyAperture(pose, pose);
        }
        committedClose = !legacyClosing && phase() == PHASE_CLOSING ? savedCloseReason(tag) : null;
        lifetimeTicks = Math.max(0, tag.getInt("Lifetime"));
        // BETA3_PAIR_ORDER_MIGRATION: beta2 has at most one current pair per opener. If old
        // data contains more than one, saved age has priority and the pair UUID breaks ties.
        boolean hasPairOrder = tag.contains("PairOrder", net.minecraft.nbt.Tag.TAG_LONG);
        pairOpeningOrder = hasPairOrder ? tag.getLong("PairOrder") : -1L - lifetimeTicks;
        emergencyPair = tag.getBoolean("EmergencyPair") || emergencyEntrance;
        specialtyDisplay = tag.getBoolean("SpecialtyDisplay");
        // A saved uncommitted entrance cannot resume the vanished request or its ticket job.
        pairSealed = tag.getBoolean("PairSealed") || hasPairOrder && pairOpeningOrder == 0;
        initialOverlap = !legacyClosing && !pairSealed && tag.hasUUID("InitialOverlap")
                ? tag.getUUID("InitialOverlap") : null;
        ticketHeld = tag.getBoolean("TicketHeld");
        ticketValidated = false;
        // Readiness is live. Reloaded endpoints must find their actual counterpart again.
        entityData.set(TRANSMISSION_ENABLED, false);
        setBoundingBox(makeBoundingBox());
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putInt("PortalFormat", 2);
        if (initialOverlap != null) tag.putUUID("InitialOverlap", initialOverlap);
        else tag.remove("InitialOverlap");
        if (emergencyEntrance) tag.putBoolean("EmergencyEntrance", true);
        if (emergencyPair) tag.putBoolean("EmergencyPair", true);
        if (specialtyDisplay) tag.putBoolean("SpecialtyDisplay", true);
        // A third party can serialize an entity directly even when vanilla honors
        // shouldBeSaved(). Such a copy must never restore as an ordinary public portal.
        if (passage != null || pairSealed || hasClosingPassage()) tag.putBoolean("PairSealed", true);
        tag.putLong("PairOrder", passage == null ? pairOpeningOrder : 0L);
        // 【迁移】 LEGACY_1_0_1_MIGRATION: if saved mid-animation a second boot must also skip settlement.
        if (legacyClosing) tag.putBoolean("LegacySafeClose", true);
        tag.putInt("OpeningOverride", entityData.get(OPEN_OVERRIDE));
        tag.putBoolean("EarlyReady", entityData.get(EARLY_READY));
        tag.putFloat("CloseStartScale", entityData.get(CLOSE_SCALE));
        if (committedClose != null) tag.putString("CommittedClose", committedClose.name());
        if (entityData.get(CLOSE_RADIUS) >= 0) tag.putFloat("CloseRadius", entityData.get(CLOSE_RADIUS));
        if (entityData.get(QUIET_OPENING)) tag.putBoolean("QuietOpening", true);
        if (guardedPath != null) tag.put("CloseAperture", guardedPath.save());
        if (phase() == PHASE_REWINDING_CLOSE) {
            tag.putInt("BeforeClosePhase", beforeClosePhase);
            tag.putInt("BeforeCloseTicks", beforeCloseTicks);
            if (beforeCloseEarly) tag.putBoolean("BeforeCloseEarly", true);
        }
        if (shotSettings != null) tag.put("ShotSettings", shotSettings.save());
        tag.putUUID("Owner", ownerId);
        tag.putUUID("Pair", pairId);
        tag.putUUID("Partner", partnerId);
        tag.putString("PartnerDimension", partnerDimension.toString());
        tag.putInt("Style", entityData.get(STYLE));
        tag.putInt("Normal", normal().get3DDataValue());
        tag.putInt("Phase", phase());
        tag.putInt("PhaseTicks", phaseTicks());
        tag.putInt("Lifetime", lifetimeTicks);
        tag.putBoolean("TicketHeld", ticketHeld);
    }

    private void restoreTrialOpening(float radius) {
        // HOLD_REWIND_MIGRATION: the earlier test revision saved only the reopening radius.
        // Recover its remaining geometric opening once, with no replay of the shot effects.
        int duration = openingDuration();
        int first = 0;
        while (first < duration && openingScale((float)first / duration, duration) < radius) first++;
        entityData.set(PHASE_TICKS, Math.min(duration, first + phaseTicks()));
        entityData.set(QUIET_OPENING, true);
    }

    @Nullable private static CloseReason savedCloseReason(CompoundTag tag) {
        if (!tag.contains("CommittedClose", net.minecraft.nbt.Tag.TAG_STRING)) return null;
        try {
            return CloseReason.valueOf(tag.getString("CommittedClose"));
        } catch (IllegalArgumentException invalid) {
            return CloseReason.CANCELLED;
        }
    }
}
