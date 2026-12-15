package cn.zzydd.mcmod.rick_technology.config;

/**
 * Emitter energy cost calculation mode.
 * <ul>
 *   <li>MULTIPLE: cost scales linearly with radius (radius × N -> cost × N).</li>
 *   <li>EXPONENT: cost scales with the covered area (radius × N -> cost × N²).</li>
 * </ul>
 */
public enum EmitterCalculationMode {
    MULTIPLE,
    EXPONENT
}
