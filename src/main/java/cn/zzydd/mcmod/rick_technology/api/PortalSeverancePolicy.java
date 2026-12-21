package cn.zzydd.mcmod.rick_technology.api;

import cn.zzydd.mcmod.rick_technology.config.PortalClosingDamageMode;
import cn.zzydd.mcmod.rick_technology.portal.PortalEntity;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;

/**
 * Optional replacement for one owner-initiated close, offered on {@link PortalLifecycle.Closing}.
 * The base owns the last aperture, both endpoints, real peek sessions, damage attribution and
 * the single attempt per target. Implementations own their eligibility and damage rules.
 * All callbacks run on the server thread, only if the close actually settles.
 */
public interface PortalSeverancePolicy {
    /** Called per endpoint after all same-tick authority checks. Return OFF if no longer authorized. */
    PortalClosingDamageMode mode(PortalEntity endpoint, PortalClosingDamageMode configured);

    /** Use the full footprint about the last center instead of the final shrinking aperture. */
    default boolean useFullFace() { return false; }

    /** Additional filter after the chosen mode. A rejection does not consume a target. */
    boolean canHit(PortalEntity endpoint, LivingEntity target);

    /** Perform one hit using the supplied source. A false result never retries native damage. */
    boolean hurt(PortalEntity endpoint, LivingEntity target, DamageSource source);
}
