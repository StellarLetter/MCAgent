package me.stellarletter.mcagent;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

/**
 * Local budget for QQ proactive (no {@code msg_id}) group messages. QQ's
 * limits are per bot per minute, per group per minute and per group per day;
 * this class keeps sliding windows for the minute limits and persisted daily
 * counters. The platform stays authoritative: a 40034100 / 40034105 response
 * is surfaced as the last error.
 */
public final class ProactiveMessageLimiter {
    private static final Logger LOGGER = LoggerFactory.getLogger("MCAgent");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final long WINDOW_MILLIS = 60_000L;
    private static final ZoneId ZONE = ZoneId.systemDefault();

    public record Result(boolean allowed, String reason) {
    }

    private static final class State {
        int version = 1;
        String day = "";
        Map<String, Integer> groups = new LinkedHashMap<>();
    }

    private final int botPerMinute;
    private final int groupPerMinute;
    private final int groupPerDay;
    private final Path stateFile;
    private final Deque<Long> botWindow = new ArrayDeque<>();
    private final Map<String, Deque<Long>> groupWindows = new HashMap<>();
    private final Map<String, Integer> dayCounts = new HashMap<>();
    private LocalDate day;
    private long sentCount;
    private long deniedCount;
    private String lastError = "";

    public ProactiveMessageLimiter(int botPerMinute, int groupPerMinute, int groupPerDay, Path stateFile) {
        this.botPerMinute = Math.max(1, botPerMinute);
        this.groupPerMinute = Math.max(1, groupPerMinute);
        this.groupPerDay = Math.max(1, groupPerDay);
        this.stateFile = stateFile;
        this.day = LocalDate.ofInstant(Instant.now(), ZONE);
        load();
    }

    public synchronized Result tryAcquire(String groupOpenId, long nowMillis) {
        String group = groupOpenId == null ? "" : groupOpenId.trim();
        if (group.isEmpty()) {
            return deny("missing group");
        }
        rollDay(nowMillis);
        prune(nowMillis);
        if (botWindow.size() >= botPerMinute) {
            return deny("bot per-minute proactive message limit reached");
        }
        Deque<Long> window = groupWindows.computeIfAbsent(group, key -> new ArrayDeque<>());
        if (window.size() >= groupPerMinute) {
            return deny("group per-minute proactive message limit reached");
        }
        if (dayCounts.getOrDefault(group, 0) >= groupPerDay) {
            return deny("group daily proactive message limit reached");
        }
        botWindow.addLast(nowMillis);
        window.addLast(nowMillis);
        dayCounts.merge(group, 1, Integer::sum);
        sentCount++;
        save();
        return new Result(true, "");
    }

    public synchronized void recordError(String message) {
        String text = message == null ? "" : message.trim();
        lastError = text.length() <= 240 ? text : text.substring(0, 240);
    }

    public synchronized long sent() {
        return sentCount;
    }

    public synchronized long denied() {
        return deniedCount;
    }

    public synchronized String lastError() {
        return lastError;
    }

    public synchronized String statusText() {
        return "sent=" + sentCount + " denied=" + deniedCount
                + (lastError.isBlank() ? "" : " lastError=" + lastError);
    }

    private Result deny(String reason) {
        deniedCount++;
        return new Result(false, reason);
    }

    private void rollDay(long nowMillis) {
        LocalDate today = LocalDate.ofInstant(Instant.ofEpochMilli(nowMillis), ZONE);
        if (!today.equals(day)) {
            day = today;
            dayCounts.clear();
        }
    }

    private void prune(long nowMillis) {
        long cutoff = nowMillis - WINDOW_MILLIS;
        while (!botWindow.isEmpty() && botWindow.peekFirst() <= cutoff) {
            botWindow.removeFirst();
        }
        for (Map.Entry<String, Deque<Long>> entry : groupWindows.entrySet()) {
            Deque<Long> window = entry.getValue();
            while (!window.isEmpty() && window.peekFirst() <= cutoff) {
                window.removeFirst();
            }
        }
    }

    private void load() {
        if (stateFile == null || !Files.isRegularFile(stateFile)) {
            return;
        }
        try {
            State state = GSON.fromJson(Files.readString(stateFile, StandardCharsets.UTF_8), State.class);
            if (state == null || state.version != 1) {
                return;
            }
            if (day.toString().equals(state.day) && state.groups != null) {
                for (Map.Entry<String, Integer> entry : state.groups.entrySet()) {
                    if (entry.getKey() != null && entry.getValue() != null && entry.getValue() > 0) {
                        dayCounts.put(entry.getKey(), entry.getValue());
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            lastError = "cannot read proactive state: " + e.getMessage();
            LOGGER.warn("MCAgent cannot read proactive state file {}: {}",
                    stateFile.getFileName(), e.toString());
        }
    }

    private void save() {
        if (stateFile == null) {
            return;
        }
        try {
            State state = new State();
            state.day = day.toString();
            state.groups.putAll(dayCounts);
            Files.createDirectories(stateFile.getParent());
            Path temp = stateFile.resolveSibling(stateFile.getFileName() + ".tmp");
            Files.writeString(temp, GSON.toJson(state), StandardCharsets.UTF_8);
            try {
                Files.move(temp, stateFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, stateFile, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            lastError = "cannot write proactive state: " + e.getMessage();
            LOGGER.warn("MCAgent cannot write proactive state file {}: {}",
                    stateFile.getFileName(), e.toString());
        }
    }
}
