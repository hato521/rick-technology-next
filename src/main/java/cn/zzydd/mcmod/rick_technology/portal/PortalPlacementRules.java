package cn.zzydd.mcmod.rick_technology.portal;

import cn.zzydd.mcmod.rick_technology.api.RickTechnologyApi;
import cn.zzydd.mcmod.rick_technology.config.ServerConfig;
import cn.zzydd.mcmod.rick_technology.world.SubAetherInterference;
import net.minecraft.core.BlockPos;
import cn.zzydd.mcmod.rick_technology.registry.ModSoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.server.level.*;
import net.minecraft.world.level.*;
import net.minecraft.world.phys.Vec3;
import java.util.*;

final class PortalPlacementRules {
    private PortalPlacementRules() {}
    static boolean withinWorld(ServerLevel level, PortalPlacementService.Placement placement,
                                       PortalStyle style) {
        BlockPos pos = BlockPos.containing(placement.center());
        boolean bypassesEngineLimits = style == PortalStyle.YELLOW
                && RickTechnologyApi.extremeCoordinatesEnabled();
        boolean withinEngineLimits = (bypassesEngineLimits || Level.isInSpawnableBounds(pos))
                && pos.getY() >= level.getMinBuildHeight() - 63;
        boolean bypassesBorder = style == PortalStyle.YELLOW && ServerConfig.evilMortyBypassesWorldBorder();
        boolean withinConfiguredBorder = bypassesBorder || level.getWorldBorder().isWithinBounds(pos);
        return withinEngineLimits && withinConfiguredBorder;
    }

    static boolean canFireFrom(ServerPlayer player, PortalStyle style) {
        return (style == PortalStyle.YELLOW && ServerConfig.evilMortyBypassesWorldBorder())
                || ((ServerLevel) player.level()).getWorldBorder().isWithinBounds(player.blockPosition());
    }

    static Set<ChunkPos> requiredChunks(PortalPlacementService.Placement placement) {
        Vec3 center = placement.center();
        double radius = PortalEntity.BOUNDS_RADIUS + 0.75;
        int minX = ((int)Math.floor(center.x - radius)) >> 4;
        int maxX = ((int)Math.floor(center.x + radius)) >> 4;
        int minZ = ((int)Math.floor(center.z - radius)) >> 4;
        int maxZ = ((int)Math.floor(center.z + radius)) >> 4;
        Set<ChunkPos> chunks = new LinkedHashSet<>();
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) chunks.add(new ChunkPos(x, z));
        }
        return chunks;
    }

    static boolean isInterfered(ServerLevel sourceLevel,
                                        PortalPlacementService.Placement sourcePlacement,
                                        ServerLevel targetLevel,
                                        PortalPlacementService.Placement targetPlacement,
                                        boolean bypassesOrdinaryInterference) {
        Vec3 source = sourcePlacement.center();
        Vec3 target = targetPlacement.center();
        SubAetherInterference.Strength sourceStrength = SubAetherInterference.strengthAt(
                sourceLevel, source.x, source.y, source.z);
        SubAetherInterference.Strength targetStrength = SubAetherInterference.strengthAt(
                targetLevel, target.x, target.y, target.z);
        SubAetherInterference.Strength strongest = sourceStrength.ordinal() >= targetStrength.ordinal()
                ? sourceStrength : targetStrength;
        return strongest.blocks(bypassesOrdinaryInterference);
    }

    static void playOpeningSound(ServerLevel level, BlockPos pos) {
        level.playSound(null, pos, ModSoundEvents.PORTAL_OPEN.get(), SoundSource.BLOCKS, 1.0F, 1.0F);
    }

}
