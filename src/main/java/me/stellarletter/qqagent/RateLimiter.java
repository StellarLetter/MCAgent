package me.stellarletter.qqagent;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;

/** Per-user cooldown and sliding one-minute limits. */
public final class RateLimiter {
    private final long cooldownNanos;
    private final int perUserPerMinute;
    private final int perGroupPerMinute;
    private final Map<String, Deque<Long>> userTimes = new HashMap<>();
    private final Map<String, Deque<Long>> groupTimes = new HashMap<>();
    private final long windowNanos = 60_000_000_000L;

    public RateLimiter(int cooldownSeconds, int perUserPerMinute, int perGroupPerMinute) {
        this.cooldownNanos = cooldownSeconds * 1_000_000_000L;
        this.perUserPerMinute = perUserPerMinute;
        this.perGroupPerMinute = perGroupPerMinute;
    }

    /** userKey must already include the group (group|member), so users are scoped per group. */
    public synchronized boolean tryAcquire(String userKey, String groupKey, long nowNanos) {
        long cutoff = nowNanos - windowNanos;
        Deque<Long> user = userTimes.computeIfAbsent(userKey, ignored -> new ArrayDeque<>());
        Deque<Long> group = groupTimes.computeIfAbsent(groupKey, ignored -> new ArrayDeque<>());
        prune(user, cutoff);
        prune(group, cutoff);

        if (cooldownNanos > 0 && !user.isEmpty() && nowNanos - user.peekLast() < cooldownNanos) {
            return false;
        }
        if (perUserPerMinute > 0 && user.size() >= perUserPerMinute) {
            return false;
        }
        if (perGroupPerMinute > 0 && group.size() >= perGroupPerMinute) {
            return false;
        }

        user.addLast(nowNanos);
        group.addLast(nowNanos);
        return true;
    }

    private static void prune(Deque<Long> times, long cutoff) {
        while (!times.isEmpty() && times.peekFirst() < cutoff) {
            times.removeFirst();
        }
    }
}
