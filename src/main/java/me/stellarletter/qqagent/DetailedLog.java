package me.stellarletter.qqagent;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Detailed trace log written to a dedicated file (config {@code agent.detailedLog} /
 * {@code agent.detailedLogFile}, relative to the server directory).
 *
 * <p>Unlike the Minecraft log this file may contain QQ message text, prompts,
 * model replies and tool arguments/results, so it is for debugging only and must
 * not be shared publicly. Secrets (appSecret, API key, access token) are never
 * written here. One line per event, UTF-8, appended; the file is rolled to
 * {@code <name>.1} when it exceeds {@link #MAX_BYTES} the next time it is opened.</p>
 */
public final class DetailedLog {
    private static final Logger LOGGER = LoggerFactory.getLogger("QQAgent");
    private static final Object LOCK = new Object();
    private static final long MAX_BYTES = 8L * 1024 * 1024;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");
    private static PrintWriter writer;
    private static Path path;
    private static boolean enabled;

    private DetailedLog() {
    }

    /** Called at every reload: closes the previous file and opens the configured one. */
    public static void configure(Path file, boolean on) {
        synchronized (LOCK) {
            closeQuietly();
            path = file;
            enabled = on && file != null;
            if (enabled) {
                open();
            }
        }
    }

    public static boolean isEnabled() {
        synchronized (LOCK) {
            return enabled;
        }
    }

    public static Path path() {
        synchronized (LOCK) {
            return path;
        }
    }

    /** Writes one event; multi-line values are escaped onto a single line. */
    public static void event(String category, String message) {
        synchronized (LOCK) {
            if (!enabled) {
                return;
            }
            if (writer == null && !open()) {
                return;
            }
            writer.print('[');
            writer.print(LocalDateTime.now().format(TIME));
            writer.print("] [");
            writer.print(Thread.currentThread().getName());
            writer.print("] [");
            writer.print(category);
            writer.print("] ");
            writer.println(oneLine(message));
            writer.flush();
        }
    }

    /** Flattens control characters and clips to {@code maxCodePoints} for log lines. */
    public static String clip(String text, int maxCodePoints) {
        return TextSanitizer.truncateCodePoints(oneLine(text), maxCodePoints);
    }

    public static String stackTrace(Throwable error) {
        if (error == null) {
            return "";
        }
        java.io.StringWriter buffer = new java.io.StringWriter();
        error.printStackTrace(new PrintWriter(buffer));
        return clip(buffer.toString(), 4000);
    }

    private static boolean open() {
        if (path == null) {
            return false;
        }
        try {
            Path absolute = path.toAbsolutePath();
            if (absolute.getParent() != null) {
                Files.createDirectories(absolute.getParent());
            }
            try {
                if (Files.exists(absolute) && Files.size(absolute) > MAX_BYTES) {
                    Files.move(absolute, absolute.resolveSibling(absolute.getFileName() + ".1"),
                            StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (IOException ignored) {
                // Rolling is best effort; keep appending instead of losing the log.
            }
            writer = new PrintWriter(new BufferedWriter(new OutputStreamWriter(
                    Files.newOutputStream(absolute, StandardOpenOption.CREATE, StandardOpenOption.APPEND),
                    StandardCharsets.UTF_8)));
            return true;
        } catch (IOException e) {
            writer = null;
            enabled = false;
            LOGGER.warn("QQAgent detailed log disabled: cannot open {}: {}", path, e.toString());
            return false;
        }
    }

    private static void closeQuietly() {
        if (writer != null) {
            try {
                writer.flush();
                writer.close();
            } catch (RuntimeException ignored) {
                // Closing a log file must never break a reload.
            }
            writer = null;
        }
    }

    private static String oneLine(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\n') {
                out.append("\\n");
            } else if (c != '\r') {
                out.append(Character.isISOControl(c) ? ' ' : c);
            }
        }
        return out.toString();
    }
}
