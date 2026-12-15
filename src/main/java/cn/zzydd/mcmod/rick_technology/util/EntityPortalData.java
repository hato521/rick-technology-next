package cn.zzydd.mcmod.rick_technology.util;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;

import java.util.UUID;

/**
 * Entity state that was stored as NeoForge Data Attachments in the 1.21.1
 * build. Forge 1.20.1 has no attachment system, so this state lives in the
 * entity persistent data compound under the mod namespace. The exit lock is
 * re-validated every server tick and removed as soon as the entity leaves the
 * exit portal, so persisting it between saves is harmless.
 */
public final class EntityPortalData {
    private static final String EXIT_LOCK_KEY = "rick_technology:portal_exit_lock";
    private static final String YELLOW_BORDER_KEY = "rick_technology:yellow_border_pass_dimension";

    public static boolean hasExitLock(Entity entity) {
        return entity.getPersistentData().hasUUID(EXIT_LOCK_KEY);
    }

    public static UUID exitLock(Entity entity) {
        return entity.getPersistentData().getUUID(EXIT_LOCK_KEY);
    }

    public static void setExitLock(Entity entity, UUID exitPortalId) {
        entity.getPersistentData().putUUID(EXIT_LOCK_KEY, exitPortalId);
    }

    public static void removeExitLock(Entity entity) {
        entity.getPersistentData().remove(EXIT_LOCK_KEY);
    }

    public static boolean hasYellowBorderPass(Entity entity) {
        return entity.getPersistentData().contains(YELLOW_BORDER_KEY);
    }

    public static ResourceLocation yellowBorderPassDimension(Entity entity) {
        ResourceLocation parsed = ResourceLocation.tryParse(entity.getPersistentData().getString(YELLOW_BORDER_KEY));
        return parsed != null ? parsed : ResourceLocation.fromNamespaceAndPath("minecraft", "overworld");
    }

    public static void setYellowBorderPassDimension(Entity entity, ResourceLocation dimension) {
        entity.getPersistentData().putString(YELLOW_BORDER_KEY, dimension.toString());
    }

    public static void removeYellowBorderPass(Entity entity) {
        entity.getPersistentData().remove(YELLOW_BORDER_KEY);
    }

    private EntityPortalData() {
    }
}
