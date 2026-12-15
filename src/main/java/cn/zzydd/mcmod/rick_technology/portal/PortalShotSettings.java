package cn.zzydd.mcmod.rick_technology.portal;

import cn.zzydd.mcmod.rick_technology.config.GearSettings;
import cn.zzydd.mcmod.rick_technology.config.ServerConfig;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import cn.zzydd.mcmod.rick_technology.network.FacePalette;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;

/** A real shot crosses routing, ticket preparation, and entity tracking boundaries. Both ends
 * carry this immutable value so none of those stages re-read the shooter's current preferences. */
public record PortalShotSettings(int lifetimeTicks, int openTicks, int closeTicks,
                                 FacePalette palette, float speed, int variation, int seed) {
    public static PortalShotSettings capture(ServerPlayer owner, PortalGunTier tier) {
        var times = GearSettings.effective(owner);
        var style = GearSettings.style(owner, tier);
        int seed = style.randomStart() ? owner.getRandom().nextInt() : owner.getUUID().hashCode();
        return new PortalShotSettings(times.lifetimeTicks(), times.openTicks(), times.closeTicks(),
                style.palette(), style.speed(), style.variation(), seed);
    }

    static PortalShotSettings read(CompoundTag tag) {
        int open = tag.getInt("Open"), close = tag.getInt("Close"), life = tag.getInt("Duration");
        if (open < 1 || open > 200) open = ServerConfig.portalOpenTicks();
        if (close < 1 || close > 200) close = ServerConfig.portalCloseTicks();
        if (life < 20 || life > 72000) life = ServerConfig.maxPortalOpenTicks();
        if (life <= open) life = (open / 20 + 1) * 20;
        float speed = tag.getFloat("Speed");
        if (!(speed >= .5F && speed <= 2F)) speed = 1F;
        int variation = tag.contains("Variation") ? tag.getInt("Variation") : 1;
        return new PortalShotSettings(life, open, close, FacePalette.read(tag), speed,
                variation >= 0 && variation <= 2 ? variation : 1, tag.getInt("Seed"));
    }

    CompoundTag save() {
        var tag = new CompoundTag();
        tag.putInt("Open", openTicks);
        tag.putInt("Close", closeTicks);
        tag.putInt("Duration", lifetimeTicks);
        tag.putIntArray(FacePalette.KEY, palette.colors());
        tag.putFloat("Speed", speed);
        tag.putInt("Variation", variation);
        tag.putInt("Seed", seed);
        return tag;
    }
}
