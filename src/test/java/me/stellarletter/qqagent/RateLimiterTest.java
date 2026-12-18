package me.stellarletter.qqagent;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class RateLimiterTest {
    private static final long SECOND = 1_000_000_000L;

    @Test
    void cooldownAndUserLimitAreEnforced() {
        RateLimiter limiter = new RateLimiter(3, 2, 10);
        long t0 = 100 * SECOND;

        assertTrue(limiter.tryAcquire("g|u1", "g", t0));
        assertFalse(limiter.tryAcquire("g|u1", "g", t0 + 1 * SECOND));
        assertTrue(limiter.tryAcquire("g|u1", "g", t0 + 3 * SECOND));
        assertFalse(limiter.tryAcquire("g|u1", "g", t0 + 6 * SECOND));
        assertTrue(limiter.tryAcquire("g|u1", "g", t0 + 61 * SECOND));
    }

    @Test
    void groupLimitIsSharedAcrossUsers() {
        RateLimiter limiter = new RateLimiter(0, 10, 2);

        assertTrue(limiter.tryAcquire("g|u1", "g", 0));
        assertTrue(limiter.tryAcquire("g|u2", "g", SECOND));
        assertFalse(limiter.tryAcquire("g|u3", "g", 2 * SECOND));
        assertTrue(limiter.tryAcquire("other|u3", "other", 2 * SECOND));
    }
}
