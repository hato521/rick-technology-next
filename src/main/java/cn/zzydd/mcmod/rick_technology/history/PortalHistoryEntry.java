package cn.zzydd.mcmod.rick_technology.history;

import cn.zzydd.mcmod.rick_technology.portal.PortalStyle;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.BlockPos;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData;
import cn.zzydd.mcmod.rick_technology.portal.PortalPlacementService;

import java.util.UUID;

public record PortalHistoryEntry(UUID id, Endpoint source, Endpoint destination,
                                 PortalStyle style, long createdAt) {
    public static PortalHistoryEntry opened(
            UUID pairId, ResourceLocation sourceDimension,
            PortalPlacementService.Placement sourcePlacement,
            PortalGunData.Target target, PortalStyle style) {
        BlockPos sourcePos = BlockPos.containing(sourcePlacement.center());
        PortalHistoryEntry.Endpoint source = new PortalHistoryEntry.Endpoint(
                sourcePos.getX(), sourcePos.getY(), sourcePos.getZ(), sourceDimension,
                sourcePlacement.normal().getAxis() == net.minecraft.core.Direction.Axis.Y);
        PortalHistoryEntry.Endpoint destination = new PortalHistoryEntry.Endpoint(
                target.x(), target.y(), target.z(), target.dimension(), target.horizontal());
        return new PortalHistoryEntry(pairId, source, destination, style, System.currentTimeMillis());
    }

    public record Endpoint(int x, int y, int z, ResourceLocation dimension, boolean horizontal) {
    }
}
