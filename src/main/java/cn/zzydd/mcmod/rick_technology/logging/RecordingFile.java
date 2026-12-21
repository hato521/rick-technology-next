package cn.zzydd.mcmod.rick_technology.logging;

import org.apache.logging.log4j.Level;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.OffsetDateTime;

/** Full multi-mod transcript, independent of the size and retention of the regular rolling logger. */
public final class RecordingFile implements AutoCloseable {
    public static final String START = "#-------------录制开始----------------";
    public static final String END = "#-------------录制结束----------------";
    private final BufferedWriter out;

    public RecordingFile(Path path) throws IOException {
        Files.createDirectories(path.getParent());
        out = Files.newBufferedWriter(path, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
    }

    public void append(Level level, String message, Throwable failure) throws IOException {
        if (!message.equals(START) && !message.equals(END)) {
            out.write(OffsetDateTime.now() + " [" + Thread.currentThread().getName() + "/" + level + "] ");
        }
        out.write(message);
        out.newLine();
        if (failure != null) {
            StringWriter stack = new StringWriter();
            failure.printStackTrace(new PrintWriter(stack));
            out.write(stack.toString());
        }
        out.flush();
    }

    @Override public void close() throws IOException { out.close(); }
}
