package cn.zzydd.mcmod.rick_technology.api;

import cn.zzydd.mcmod.rick_technology.Diagnostics;

/**
 * A mod's channel in the local Rick Technology diagnostic log and administrator recording.
 * Register once during mod construction. Arguments after the event name are alternating
 * field names and values. Keep the original Throwable separate from the event fields.
 * The base owns levels, files, retention and recording. Gate expensive samples with isDetailed().
 */
public interface RickDiagnostics {
    /**
     * @param modId complete Forge mod ID
     * @param packageName the mod's Java package, without a trailing dot
     * @param markers optional distinctive text or transformed method fragments, e.g. a Mixin prefix
     */
    static RickDiagnostics register(String modId, String packageName, String... markers) {
        return Diagnostics.register(modId, packageName, markers);
    }

    boolean isDetailed();
    void debug(String event, Object... fields);
    void info(String event, Object... fields);
    void warn(String event, Object... fields);
    void warn(String event, Throwable failure, Object... fields);
    void error(String event, Throwable failure, Object... fields);
    void fatal(String event, Throwable failure, Object... fields);

    /** Only for a hook wrapping MinecraftServer.runServer's original error call during shutdown.
     * The original operation always runs. Normal logging needs no hook. */
    static void observeServerError(String message, Throwable failure, Runnable original) {
        Diagnostics.observeServerError(message, failure, original);
    }
}
