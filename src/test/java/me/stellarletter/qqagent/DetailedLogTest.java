package me.stellarletter.qqagent;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DetailedLogTest {
    @AfterEach
    void disable() {
        DetailedLog.configure(null, false);
    }

    @Test
    void writesEscapedEventsToConfiguredFile(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("logs").resolve("qqagent-detailed.log");

        DetailedLog.configure(file, true);
        DetailedLog.event("receive", "hello\nworld");

        DetailedLog.configure(null, false);
        String content = Files.readString(file, StandardCharsets.UTF_8);
        assertTrue(content.contains("[receive] hello\\nworld"), content);
    }

    @Test
    void writesNothingWhenDisabled(@TempDir Path dir) {
        Path file = dir.resolve("disabled.log");

        DetailedLog.configure(file, false);
        DetailedLog.event("receive", "hello");

        assertFalse(Files.exists(file));
    }

    @Test
    void clipFlattensNewlinesAndTruncates(@TempDir Path dir) {
        String clipped = DetailedLog.clip("a\nb\nc", 4);

        assertTrue(clipped.startsWith("a\\nb"), clipped);
        assertFalse(clipped.contains("\n"));
    }
}
