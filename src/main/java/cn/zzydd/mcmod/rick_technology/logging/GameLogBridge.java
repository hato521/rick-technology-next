package cn.zzydd.mcmod.rick_technology.logging;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Configuration;
import org.apache.logging.log4j.core.config.LoggerConfig;
import org.apache.logging.log4j.core.config.Property;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.util.*;
import java.util.function.BiConsumer;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Pattern;

/** One tap for all registered sources. Never change Forge logger levels or consume the original event. */
public final class GameLogBridge extends AbstractAppender implements PropertyChangeListener,AutoCloseable {
    // Registration can race Forge's parallel mod constructors. Log reads never acquire a mod lock.
    private static final List<Source> SOURCES = new CopyOnWriteArrayList<>();
    private static final Pattern PACKAGE = Pattern.compile(
            "\\p{javaJavaIdentifierStart}\\p{javaJavaIdentifierPart}*(?:\\.\\p{javaJavaIdentifierStart}\\p{javaJavaIdentifierPart}*)*");
    static { register("rick_technology", "cn.zzydd.mcmod.rick_technology"); }

    private record Source(String id, String label, String prefix, List<String> markers, Pattern token) {
        boolean matches(String text) {
            if (text == null) return false;
            if (text.contains(prefix) || (text.contains(id) && token.matcher(text).find())) return true;
            for (String marker : markers) if (text.contains(marker)) return true;
            return false;
        }

        boolean frame(StackTraceElement frame) {
            if (frame.getClassName().startsWith(prefix)) return true;
            for (String marker : markers) if (frame.getMethodName().contains(marker)) return true;
            return false;
        }
    }

    // Keep the repeated source tag short. Family tags are uppercase, other Forge IDs are
    // lowercase. Reserve BASE and never collapse two distinct registered IDs onto one tag.
    private static String label(String id) {
        if (id.equals("rick_technology")) return "BASE";
        String prefix = "rick_technology_";
        if (!id.startsWith(prefix)) return id;
        String suffix = id.substring(prefix.length());
        return suffix.isEmpty() || suffix.equals("base") ? id : suffix.toUpperCase(Locale.ROOT);
    }

    public static synchronized String register(String id, String packageName, String... markers) {
        if (!id.matches("[a-z][a-z0-9_]{1,63}") || !PACKAGE.matcher(packageName).matches())
            throw new IllegalArgumentException("Expected a mod ID and Java package");
        List<String> names = List.of(markers);
        if (names.stream().anyMatch(String::isBlank)) throw new IllegalArgumentException("Empty log marker");
        for (Source source : SOURCES) {
            if (!source.id.equals(id)) continue;
            if (source.prefix.equals(packageName + ".") && source.markers.equals(names)) return source.label;
            throw new IllegalArgumentException("Conflicting log registration for " + id);
        }
        // Shared prefixes are common among related mods. A longer ID alone cannot match a shorter one.
        Pattern token = Pattern.compile("(?<![a-zA-Z0-9_])" + Pattern.quote(id) + "(?![a-zA-Z0-9_])");
        String label = label(id);
        SOURCES.add(new Source(id, label, packageName + ".", names, token));
        return label;
    }

    private final LoggerContext game;
    private final BiConsumer<String, LogEvent> sink;
    private final ThreadLocal<Boolean> forwarding=ThreadLocal.withInitial(() -> false);
    private final List<LoggerConfig> attached=new ArrayList<>();
    private volatile boolean debug,closed;

    public GameLogBridge(LoggerContext game,boolean debug,BiConsumer<String, LogEvent> sink) {
        super("RickTechnologyErrorBridge",null,null,true,Property.EMPTY_ARRAY);
        this.game=game;this.debug=debug;this.sink=sink;
        game.addPropertyChangeListener(this);
        attach();
    }
    public void setDebug(boolean enabled) { debug=enabled;attach(); }
    @Override public void propertyChange(PropertyChangeEvent event) {
        if (LoggerContext.PROPERTY_CONFIG.equals(event.getPropertyName())) attach();
    }
    private synchronized void attach() {
        if (closed) return;
        for (LoggerConfig logger:attached) logger.removeAppender(getName());
        attached.clear();
        Configuration config=game.getConfiguration();
        start();config.addAppender(this);
        attached.add(config.getRootLogger());
        // Non-additive loggers never reach the root. Attach once at each such branch too.
        for (LoggerConfig logger:config.getLoggers().values())
            if (logger!=config.getRootLogger() && !logger.isAdditive()) attached.add(logger);
        for (LoggerConfig logger:attached) logger.addAppender(this,debug?Level.WARN:Level.ERROR,null);
        // LoggerConfig appender controls update atomically. updateLoggers() is unnecessary here
        // and would emit PROPERTY_CONFIG again, recursively re-entering this listener.
    }
    @Override public void append(LogEvent event) {
        if (closed || forwarding.get() || !event.getLevel().isMoreSpecificThan(debug?Level.WARN:Level.ERROR)) return;
        forwarding.set(true);
        try {
            String sources = sources(event.getLoggerName(),
                    event.getMessage() == null ? null : event.getMessage().getFormattedMessage(), event.getThrown());
            if (!sources.isEmpty()) sink.accept(sources, event);
        } finally { forwarding.remove(); }
    }

    /** Walk the cause/suppressed graph once, including transformed Mixin frames. */
    public static String sources(String logger, String message, Throwable thrown) {
        var matched = new LinkedHashSet<String>();
        match(matched, logger, beforeInventory(message));
        if (thrown != null) {
            Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
            var pending = new ArrayDeque<Throwable>();
            pending.add(thrown);
            while (!pending.isEmpty()) {
                Throwable error = pending.removeFirst();
                if (!seen.add(error)) continue;
                match(matched, error.getClass().getName(), beforeInventory(error.getMessage()));
                StackTraceElement[] frames = error.getStackTrace();
                for (Source source : SOURCES) {
                    if (matched.contains(source.label)) continue;
                    for (StackTraceElement frame : frames) {
                        if (source.frame(frame)) {
                            matched.add(source.label);
                            break;
                        }
                    }
                }
                if (error.getCause() != null) pending.add(error.getCause());
                Collections.addAll(pending, error.getSuppressed());
            }
        }
        return String.join("+", matched);
    }

    private static void match(Set<String> matched, String name, String message) {
        for (Source source : SOURCES)
            if (source.matches(name) || source.matches(message)) matched.add(source.label);
    }

    // An installed-mod list alone is not attribution. The original report remains intact in the log.
    private static String beforeInventory(String message) {
        int at = message == null ? -1 : message.indexOf("-- System Details --");
        return at < 0 ? message : message.substring(0, at);
    }

    @Override public synchronized void close() {
        closed=true;game.removePropertyChangeListener(this);
        for (LoggerConfig logger:attached) logger.removeAppender(getName());
        attached.clear();stop();
    }
}
