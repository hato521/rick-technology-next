package cn.zzydd.mcmod.rick_technology;

import cn.zzydd.mcmod.rick_technology.logging.GameLogBridge;
import cn.zzydd.mcmod.rick_technology.logging.ModFileLog;
import java.io.IOException;
import cn.zzydd.mcmod.rick_technology.logging.RecordingFile;
import cn.zzydd.mcmod.rick_technology.logging.RecordingSession;
import java.nio.file.Path;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.message.ParameterizedMessage;

/** Direct base diagnostics and the related Forge exceptions share one sink for the life of the process. */
public final class Diagnostics {
    private static final Logger GAME = LogManager.getLogger("rick_technology");
    private static volatile Logger output = GAME;
    private static volatile boolean debug;
    private static ModFileLog file;
    private static GameLogBridge bridge;

    private static volatile RecordingFile recording;
    private static boolean configuredDebug;

    // Debug config controls gameplay hints independently. The recording only changes these file logger levels.
    private static final RecordingSession.Sink RECORDER = new RecordingSession.Sink() {
        @Override public void start(Path path) throws IOException {
            synchronized (Diagnostics.class) {
                recording = new RecordingFile(path);
                levels(true);
                write(Level.INFO, RecordingFile.START, null);
            }
        }

        @Override public void stop() {
            synchronized (Diagnostics.class) {
                if (recording == null) return;
                write(Level.INFO, RecordingFile.END, null);
                try { recording.close(); }
                catch (IOException failure) { GAME.error("Closing diagnostic recording", failure); }
                recording = null;
                levels(configuredDebug);
            }
        }
    };

    private Diagnostics() {}

    public static synchronized void initialize(Path directory, String side) {
        RecordingSession.register("rick_technology", RECORDER);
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
        write(level, message.getFormattedMessage(), message.getThrowable());
    }

    private static void capture(LogEvent event) {
        // If file I/O failed, the original Forge event is already in the game log.
        if (output == GAME || (!debug && !event.getLevel().isMoreSpecificThan(Level.ERROR))) return;
        var message = event.getMessage();
        write(event.getLevel(), "GAME_LOG_CAPTURED source=" + event.getLoggerName() + " sourceThread="
                + event.getThreadName() + "\n" + (message == null ? "" : message.getFormattedMessage()), event.getThrown());
    }

    private static synchronized void write(Level level, String message, Throwable failure) {
        if (recording != null) {
            try { recording.append(level, message, failure); }
            catch (IOException io) { GAME.error("Writing diagnostic recording", io); }
        }
        Logger destination = output;
        try {
            destination.log(level, message, failure);
        } catch (RuntimeException ioFailure) {
            if (destination == GAME) return;
            synchronized (Diagnostics.class) {
                if (output == destination) {
                    output = GAME;
                    GAME.error("Could not write the Rick Technology diagnostic log", ioFailure);
                }
            }
            GAME.log(level, message, failure);
        }
    }
}
