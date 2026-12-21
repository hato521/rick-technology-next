package cn.zzydd.mcmod.rick_technology;

import cn.zzydd.mcmod.rick_technology.logging.GameLogBridge;
import cn.zzydd.mcmod.rick_technology.logging.ModFileLog;
import java.io.IOException;
import cn.zzydd.mcmod.rick_technology.logging.RecordingFile;
import cn.zzydd.mcmod.rick_technology.api.RickDiagnostics;
import java.nio.file.Path;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.message.ParameterizedMessage;

/** One writer per JVM for the base, registered extensions and attributed Forge exceptions. */
public final class Diagnostics {
    private static final Logger GAME = LogManager.getLogger("rick_technology");
    private static volatile Logger output = GAME;
    private static volatile boolean debug;
    private static ModFileLog file;
    private static GameLogBridge bridge;

    private static RecordingFile recording;
    private static boolean configuredDebug;
    private static final ThreadLocal<Throwable> SERVER_ERROR = new ThreadLocal<>();
    private static final ThreadLocal<Boolean> FALLBACK = new ThreadLocal<>();

    // RecordingSession owns permissions and disconnect handling. One lock makes the markers
    // and the level changes atomic with respect to direct, bridged and extension writes.
    public static synchronized void startRecording(Path path) throws IOException {
        if (recording != null) throw new IllegalStateException("Recording already active");
        recording = new RecordingFile(path);
        levels(true);
        write(Level.INFO, RecordingFile.START, null);
    }

    public static synchronized void stopRecording() {
        if (recording == null) return;
        try {
            write(Level.INFO, RecordingFile.END, null);
            recording.close();
        } catch (IOException failure) {
            fallback(Level.ERROR, "Closing diagnostic recording", failure);
        } finally {
            recording = null;
            levels(configuredDebug);
        }
    }

    private Diagnostics() {}

    public static synchronized void initialize(Path directory, String side) {
        if (file != null) return;
        try {
            file = ModFileLog.open(directory, side, debug);
            output = file.logger();
        } catch (IOException | RuntimeException | LinkageError failure) {
            GAME.error("Could not open Rick Technology diagnostic log in {}", directory, failure);
            return;
        }
        try {
            bridge = new GameLogBridge((LoggerContext) LogManager.getContext(false), debug, Diagnostics::capture);
        } catch (RuntimeException | LinkageError failure) {
            error("Could not attach the game log to the Rick Technology diagnostic log", failure);
        }
    }

    public static synchronized void setDebug(boolean enabled) {
        configuredDebug = enabled;
        levels(enabled || recording != null);
        if (enabled) info("LOG_READY path={} levels=DEBUG/INFO/WARN/ERROR/FATAL", file == null ? "game log" : file.file());
    }

    private static void levels(boolean enabled) {
        if (!enabled) debug = false;
        if (file != null) file.setDebug(enabled);
        if (bridge != null) bridge.setDebug(enabled);
        debug = enabled;
    }

    public static boolean isDetailed() { return debug; }
    public static void debug(String message, Object... args) { emit(Level.DEBUG, message, args); }
    public static void info(String message, Object... args) { emit(Level.INFO, message, args); }
    public static void warn(String message, Object... args) { emit(Level.WARN, message, args); }
    public static void error(String message, Object... args) { emit(Level.ERROR, message, args); }
    public static void fatal(String message, Object... args) { emit(Level.FATAL, message, args); }

    private static void emit(Level level, String pattern, Object[] args) {
        if (!debug && !level.isMoreSpecificThan(Level.ERROR)) return;
        var message = new ParameterizedMessage(pattern, args);
        StringBuilder text = new StringBuilder(96).append("[BASE] ");
        message.formatTo(text);
        write(level, text.toString(), message.getThrowable());
    }

    public static RickDiagnostics register(String id, String packageName, String... markers) {
        if ("rick_technology".equals(id)) throw new IllegalArgumentException("Reserved base log ID");
        String label = GameLogBridge.register(id, packageName, markers);
        return new Channel("[" + label + "] event=");
    }

    private record Channel(String prefix) implements RickDiagnostics {
        @Override public boolean isDetailed() { return Diagnostics.isDetailed(); }
        @Override public void debug(String event, Object... fields) { log(Level.DEBUG, event, null, fields); }
        @Override public void info(String event, Object... fields) { log(Level.INFO, event, null, fields); }
        @Override public void warn(String event, Object... fields) { log(Level.WARN, event, null, fields); }
        @Override public void warn(String event, Throwable failure, Object... fields) { log(Level.WARN, event, failure, fields); }
        @Override public void error(String event, Throwable failure, Object... fields) { log(Level.ERROR, event, failure, fields); }
        @Override public void fatal(String event, Throwable failure, Object... fields) { log(Level.FATAL, event, failure, fields); }

        private void log(Level level, String event, Throwable failure, Object[] fields) {
            if (!debug && !level.isMoreSpecificThan(Level.ERROR)) return;
            StringBuilder text = new StringBuilder(96).append(prefix).append(event);
            for (int i = 0; i + 1 < fields.length; i += 2)
                text.append(' ').append(fields[i]).append('=').append(fields[i + 1]);
            write(level, text.toString().replace('\n', ' ').replace('\r', ' ').replace('\t', ' '), failure);
        }
    }

    // The main addon's ServerErrorLogMixin wraps only the native runServer error call. It can
    // still reach our file after game logger shutdown. Suppress just this synchronous echo.
    public static void observeServerError(String message, Throwable failure, Runnable original) {
        Throwable previous = SERVER_ERROR.get();
        try {
            if (failure != null && previous != failure) {
                String sources = GameLogBridge.sources(null, message, failure);
                if (!sources.isEmpty()) {
                    SERVER_ERROR.set(failure);
                    captured(Level.ERROR, "[" + sources + "] event=SERVER_ERROR source=net.minecraft.server.MinecraftServer\n"
                            + message, failure);
                }
            }
        } finally {
            try { original.run(); }
            finally {
                if (previous == null) SERVER_ERROR.remove(); else SERVER_ERROR.set(previous);
            }
        }
    }

    private static void capture(String sources, LogEvent event) {
        if (FALLBACK.get() != null || (event.getThrown() != null && event.getThrown() == SERVER_ERROR.get())) return;
        var message = event.getMessage();
        captured(event.getLevel(), "[" + sources + "] event=GAME_LOG_CAPTURED source=" + event.getLoggerName()
                + " sourceThread=" + event.getThreadName() + " sourceTimeMillis=" + event.getTimeMillis()
                + "\n" + (message == null ? "" : message.getFormattedMessage()), event.getThrown());
    }

    private static synchronized void captured(Level level, String message, Throwable failure) {
        // Captured events already reach Forge. Never send them back a second time, even on I/O failure.
        output(level, message, failure, true);
    }

    private static synchronized void write(Level level, String message, Throwable failure) {
        output(level, message, failure, false);
    }

    private static void output(Level level, String message, Throwable failure, boolean fromGame) {
        if (!debug && !level.isMoreSpecificThan(Level.ERROR)) return;
        if (recording != null) {
            try { recording.append(level, message, failure); }
            catch (IOException io) { fallback(Level.ERROR, "Writing diagnostic recording", io); }
        }
        if (output != GAME) {
            try {
                output.log(level, message, failure);
                return;
            } catch (RuntimeException ioFailure) {
                output = GAME;
                fallback(Level.ERROR, "Could not write the Rick Technology diagnostic log", ioFailure);
            }
        }
        if (!fromGame) fallback(level, message, failure);
    }

    private static void fallback(Level level, String message, Throwable failure) {
        if (FALLBACK.get() != null) return;
        FALLBACK.set(true);
        try { GAME.log(level, message, failure); }
        catch (RuntimeException ignored) { /* A failing game appender must not break gameplay. */ }
        finally { FALLBACK.remove(); }
    }
}
