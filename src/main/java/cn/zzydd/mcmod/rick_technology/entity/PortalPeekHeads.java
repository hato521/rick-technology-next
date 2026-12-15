package cn.zzydd.mcmod.rick_technology.entity;

import cn.zzydd.mcmod.rick_technology.Diagnostics;
import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import cn.zzydd.mcmod.rick_technology.portal.PortalPeek;
import cn.zzydd.mcmod.rick_technology.registry.ModEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectUtil;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.event.entity.living.LivingBreatheEvent;
import net.minecraftforge.event.entity.living.LivingKnockBackEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fluids.FluidType;
import javax.annotation.Nullable;
import java.util.function.BiPredicate;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Mod.EventBusSubscriber(modid = RickPortalTechnology.MOD_ID)
public final class PortalPeekHeads {
    private PortalPeekHeads() {}
    // Keys are observation generations. Both listeners and damage run synchronously on the server game thread.
    private static final Map<UUID, PortalPeekHead> HEADS = new HashMap<>();
    private static final ThreadLocal<ServerPlayer> HURT_THROUGH_HEAD = new ThreadLocal<>();

    public static void initialize(IEventBus bus) {
        bus.addListener(PortalPeekHeads::attributes);
        PortalPeek.addListener(new PortalPeek.Listener() {
            @Override public void updated(PortalPeek.Session session) {
                if (!session.viewReady()) return;
                PortalPeekHead head = HEADS.get(session.id());
                if (head != null && !head.isRemoved()) {
                    head.follow(session);
                    return;
                }
                ServerLevel level = (ServerLevel)session.target().level();
                head = ModEntities.PEEK_HEAD.get().create(level);
                if (head == null) { PortalPeek.end(session.player()); return; }
                head.follow(session);
                if (!level.addFreshEntity(head)) { PortalPeek.end(session.player()); return; }
                HEADS.put(session.id(), head);
                if (Diagnostics.isDetailed()) Diagnostics.debug("PEEK_HEAD_READY owner={} observation={} center={}",
                        session.player().getUUID(), session.id(), session.head());
            }
            @Override public void ended(PortalPeek.Session session) {
                PortalPeekHead head = HEADS.remove(session.id());
                if (head != null) head.discard();
            }
        });
    }

    private static void attributes(EntityAttributeCreationEvent event) {
        event.put(ModEntities.PEEK_HEAD.get(), LivingEntity.createLivingAttributes().build());
    }

    public static boolean any() { return !HEADS.isEmpty(); }

    public static int entityId(UUID session) {
        var head = HEADS.get(session);
        return head == null ? -1 : head.getId();
    }

    static boolean hurtOwner(ServerPlayer owner, DamageSource source, float amount) {
        ServerPlayer previous = HURT_THROUGH_HEAD.get();
        HURT_THROUGH_HEAD.set(owner);
        try {
            // ServerPlayer preserves the attacker, PvP, team, armor, invulnerability frames, totems and death location.
            return owner.hurt(source, amount);
        } finally {
            if (previous == null) HURT_THROUGH_HEAD.remove();
            else HURT_THROUGH_HEAD.set(previous);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void knockback(LivingKnockBackEvent event) {
        if (event.getEntity() == HURT_THROUGH_HEAD.get()) event.setCanceled(true);
    }

    private record Eyes(FluidState fluid, boolean bubbleColumn) {}

    private static Eyes eyes(PortalPeek.Session session) {
        ServerLevel level = (ServerLevel)session.target().level();
        Vec3 center = session.eye();
        BlockPos pos = BlockPos.containing(center);
        LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) return new Eyes(Fluids.EMPTY.defaultFluidState(), false);
        FluidState fluid = chunk.getFluidState(pos);
        if (pos.getY() + fluid.getHeight(chunk, pos) <= center.y) fluid = Fluids.EMPTY.defaultFluidState();
        return new Eyes(fluid, chunk.getBlockState(pos).is(Blocks.BUBBLE_COLUMN));
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void breathe(LivingBreatheEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer owner)) return;
        PortalPeek.Session session = PortalPeek.session(owner);
        if (session == null || !session.viewReady()) return;
        Eyes eyes = eyes(session);
        boolean air = eyes.fluid.isEmpty() || eyes.bubbleColumn;
        event.setCanRefillAir(air);
        event.setCanBreathe(air || !owner.canDrownInFluidType(eyes.fluid.getType().getFluidType())
                || MobEffectUtil.hasWaterBreathing(owner) || owner.getAbilities().invulnerable);
    }

    public static boolean lavaContact(Entity body) {
        if (body instanceof ServerPlayer owner) {
            PortalPeek.Session session = PortalPeek.session(owner);
            if (session != null && session.viewReady()) return eyes(session).fluid.is(FluidTags.LAVA);
        }
        return body.isInLava();
    }

    @Nullable public static PortalPeek.Session exposed(Entity body) {
        if (!(body instanceof ServerPlayer player)) return null;
        var session = PortalPeek.session(player);
        return session != null && session.viewReady() ? session : null;
    }

    public static FluidState eyeFluid(PortalPeek.Session session) { return eyes(session).fluid; }

    public static boolean wetForFire(Entity body) {
        var session = exposed(body);
        if (session == null) return body.isInWaterRainOrBubble();
        var eye = eyes(session);
        // Rain can land on either exposed part. Fire block contact and powder snow remain on the source body.
        return eye.fluid.is(FluidTags.WATER) || eye.bubbleColumn
                || body.level().isRainingAt(body.blockPosition())
                || body.level().isRainingAt(BlockPos.containing(body.getX(), body.getBoundingBox().maxY, body.getZ()))
                || session.target().level().isRainingAt(BlockPos.containing(session.eye()));
    }

    public static boolean extinguishingFluid(Entity body, BiPredicate<FluidType,Double> predicate) {
        var session = exposed(body);
        if (session == null) return body.isInFluidType(predicate);
        var fluid = eyes(session).fluid;
        return !fluid.isEmpty() && predicate.test(fluid.getType().getFluidType(), 1D);
    }

    @SubscribeEvent public static void stopped(ServerStoppedEvent event) { HEADS.clear(); }
}
