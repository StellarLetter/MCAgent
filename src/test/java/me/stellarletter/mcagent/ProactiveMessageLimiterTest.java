package me.stellarletter.mcagent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneId;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProactiveMessageLimiterTest {
    /** Noon today, so +61s never crosses a day boundary. */
    private static final long BASE = LocalDate.now().atTime(12, 0)
            .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();

    @Test
    void enforcesGroupMinuteLimit(@TempDir Path dir) {
        ProactiveMessageLimiter limiter = new ProactiveMessageLimiter(30, 2, 1000, dir.resolve("state.json"));

        assertTrue(limiter.tryAcquire("g", BASE).allowed());
        assertTrue(limiter.tryAcquire("g", BASE + 1000).allowed());
        ProactiveMessageLimiter.Result denied = limiter.tryAcquire("g", BASE + 2000);
        assertFalse(denied.allowed());
        assertTrue(denied.reason().contains("per-minute"));
        assertEquals(2, limiter.sent());
        assertEquals(1, limiter.denied());

        assertTrue(limiter.tryAcquire("g", BASE + 61_000).allowed());
    }

    @Test
    void enforcesBotLimitAndPersistedDailyLimit(@TempDir Path dir) {
        Path state = dir.resolve("state.json");
        ProactiveMessageLimiter limiter = new ProactiveMessageLimiter(2, 20, 2, state);
        assertTrue(limiter.tryAcquire("g1", BASE).allowed());
        assertTrue(limiter.tryAcquire("g2", BASE + 10).allowed());
        assertFalse(limiter.tryAcquire("g3", BASE + 20).allowed());

        long later = BASE + 61_000;
        assertTrue(limiter.tryAcquire("g1", later).allowed());
        assertFalse(limiter.tryAcquire("g1", later).allowed());

        ProactiveMessageLimiter reloaded = new ProactiveMessageLimiter(2, 20, 2, state);
        assertFalse(reloaded.tryAcquire("g1", later).allowed());
    }

    @Test
    void recordsLastError(@TempDir Path dir) {
        ProactiveMessageLimiter limiter = new ProactiveMessageLimiter(30, 20, 1000, dir.resolve("state.json"));
        limiter.recordError("QQ API error 40034105: no permission");
        assertTrue(limiter.lastError().contains("40034105"));
        assertTrue(limiter.statusText().contains("denied=0"));
    }
}
