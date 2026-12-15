package cn.zzydd.mcmod.rick_technology.util;

/**
 * Shared NBT tag keys for the Forge 1.20.1 port. The 1.21.1 build used Data
 * Components and Data Attachments; 1.20.1 stores the same values in item and
 * entity persistent NBT.
 */
public final class NbtKeys {
    // Portal gun item state
    public static final String GUN_ENERGY = "rick_technology:energy";
    public static final String GUN_PORTAL_FLUID = "rick_technology:portal_fluid";
    public static final String GUN_TARGET_X = "rick_technology:target_x";
    public static final String GUN_TARGET_Y = "rick_technology:target_y";
    public static final String GUN_TARGET_Z = "rick_technology:target_z";
    public static final String GUN_TARGET_DIMENSION = "rick_technology:target_dimension";
    public static final String GUN_TERMINAL_HORIZONTAL = "rick_technology:terminal_horizontal";
    public static final String GUN_SOURCE_PORTAL_DISTANCE = "rick_technology:source_portal_distance";

    // Aether crystal generator drop state
    public static final String GENERATOR_ENERGY = "rick_technology:generator_energy";
    public static final String GENERATOR_FUEL_ENERGY = "rick_technology:generator_fuel_energy";

    private NbtKeys() {
    }
}
