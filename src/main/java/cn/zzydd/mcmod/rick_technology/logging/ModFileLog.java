package cn.zzydd.mcmod.rick_technology.logging;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.config.Configuration;
import org.apache.logging.log4j.core.config.builder.api.ConfigurationBuilderFactory;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.FileAlreadyExistsException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/** A session file owns its rolling configuration independently of Forge's logging lifecycle. */
public final class ModFileLog implements AutoCloseable {
    public static final int ARCHIVES=3;
    private static final DateTimeFormatter SESSION=DateTimeFormatter.ofPattern("yyyy_MM_dd_HH-mm-ss");
    private final Configuration configuration;
    private final org.apache.logging.log4j.core.Logger logger;
    private final Path file;

    private ModFileLog(Configuration configuration, org.apache.logging.log4j.core.Logger logger, Path file) {
        this.configuration = configuration;
        this.logger = logger;
        this.file = file;
    }

    // Core Logger needs a context to resolve its configuration. Starting that context would
    // re-register the game's MCL management beans during parallel Forge mod construction.
    private static final class FileContext extends LoggerContext {
        private Configuration fileConfiguration;

        FileContext(String name) { super(name); }

        @Override public Configuration getConfiguration() {
            return fileConfiguration == null ? super.getConfiguration() : fileConfiguration;
        }
    }

    public static ModFileLog open(Path directory,String side,boolean debug) throws IOException {
        return open(directory,side,debug,Clock.systemDefaultZone());
    }

    public static ModFileLog open(Path directory,String side,boolean debug,Clock clock) throws IOException {
        return open(directory, side, debug, clock, "RickTechnologyBase");
    }

    /** Shared with the main addon. Each caller supplies its own directory and logger name. */
    public static ModFileLog open(Path directory, String side, boolean debug, Clock clock, String loggerName) throws IOException {
        if (!side.equals("client") && !side.equals("server")) throw new IllegalArgumentException("Unknown log side: "+side);
        Files.createDirectories(directory);
        // Atomic reservation prevents same-second restarts or two JVMs from sharing/overwriting a log.
        String timestamp=SESSION.format(LocalDateTime.now(clock));
        Path file;
        int collision=1;
        while (true) {
            file=directory.resolve(timestamp+(collision==1?"":"-"+collision)+".log").toAbsolutePath();
            try { Files.createFile(file);break; }
            catch (FileAlreadyExistsException occupied) { collision++; }
        }
        String session=file.getFileName().toString().replaceFirst("\\.log$","");
        FileContext context=new FileContext(loggerName+"-"+side+"-"+session);
        var builder=ConfigurationBuilderFactory.newConfigurationBuilder();
        builder.setLoggerContext(context);
        builder.setConfigurationName(loggerName+"-"+side);
        builder.setStatusLevel(Level.ERROR);
        // The JVM runs shutdown hooks concurrently: Minecraft's server thread may still be
        // saving worlds or reporting a failure when Log4j's hook closes its contexts.
        // Every event is flushed below; leave this isolated sink open until process exit.
        // Explicit close remains available for standalone tests, never a ServerStoppedEvent.
        builder.setShutdownHook("disable");
        builder.add(builder.newAppender("BaseFile","RollingFile")
            .addAttribute("fileName",file.toString())
            .addAttribute("filePattern",directory.resolve(session+"-part-%i.log").toAbsolutePath().toString())
            .addAttribute("append",true)
            .addAttribute("immediateFlush",true)
            .addAttribute("ignoreExceptions",false)
            .add(builder.newLayout("PatternLayout")
                .addAttribute("charset","UTF-8")
                .addAttribute("pattern","%d{yyyy-MM-dd HH:mm:ss.SSSXXX} ["+side+"/%t/%level] %msg%n%throwable"))
            .addComponent(builder.newComponent("Policies")
                .addComponent(builder.newComponent("SizeBasedTriggeringPolicy").addAttribute("size","1 MB")))
            .addComponent(builder.newComponent("DefaultRolloverStrategy").addAttribute("max",ARCHIVES)));
        builder.add(builder.newRootLogger(debug?Level.DEBUG:Level.ERROR).add(builder.newAppenderRef("BaseFile")));
        Configuration configuration = builder.build(false);
        context.fileConfiguration = configuration;
        try {
            configuration.start();
            var appender=configuration.getAppender("BaseFile");
            if (appender==null || !appender.isStarted()) throw new IOException("Base log appender did not start: "+file);
            return new ModFileLog(configuration, context.getLogger(loggerName), file);
        } catch (RuntimeException | IOException failure) {
            configuration.stop();throw failure;
        }
    }

    public Logger logger() { return logger; }
    public Path file() { return file; }
    public void setDebug(boolean enabled) {
        logger.setLevel(enabled ? Level.DEBUG : Level.ERROR);
    }
    @Override public void close() { configuration.stop(); }
}
