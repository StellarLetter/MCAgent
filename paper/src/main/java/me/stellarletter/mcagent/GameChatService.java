package me.stellarletter.mcagent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Predicate;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * In-game chat intake for MCAgent. The Minecraft server thread only enqueues;
 * mention detection, the per-user rate limit and activation-start calls run on
 * the low-priority MCAgent-GameChat thread. A message that @-mentions the bot
 * is a direct round; every other message is a full-channel message passed to
 * the same mention judge used for QQ full-group messages.
 */
public final class GameChatService {
    private static final Logger LOGGER = LoggerFactory.getLogger("MCAgent");
    private final List<String> botNames;
    private final RateLimiter rateLimiter;
    private final Predicate<GroupAtMessage> directActivator;
    private final Consumer<GroupAtMessage> fullMessageSink;
    private final ExecutorService executor;
    private final AtomicLong received = new AtomicLong();
    private final AtomicLong direct = new AtomicLong();
    private final AtomicLong full = new AtomicLong();
    private final AtomicLong rateLimited = new AtomicLong();
    private final AtomicLong queueDropped = new AtomicLong();
    private volatile boolean closed;

    public record Stats(long received, long direct, long full, long rateLimited, long queueDropped) {
    }

    public GameChatService(List<String> botNames, RateLimiter rateLimiter,
                           Predicate<GroupAtMessage> directActivator,
                           Consumer<GroupAtMessage> fullMessageSink) {
        List<String> names = new ArrayList<>();
        if (botNames != null) {
            for (String name : botNames) {
                if (name != null && !name.isBlank() && !names.contains(name.trim())) {
                    names.add(name.trim());
                }
            }
        }
        names.sort(Comparator.comparingInt(String::length).reversed());
        this.botNames = List.copyOf(names);
        this.rateLimiter = rateLimiter;
        this.directActivator = directActivator == null ? message -> false : directActivator;
        this.fullMessageSink = fullMessageSink == null ? message -> {
        } : fullMessageSink;
        this.executor = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "MCAgent-GameChat");
            thread.setDaemon(true);
            thread.setPriority(Thread.MIN_PRIORITY);
            return thread;
        });
    }

    /** Called from the Minecraft server thread; only enqueues. */
    public void offer(UUID playerUuid, String playerName, String content) {
        if (closed || playerUuid == null || content == null) {
            return;
        }
        try {
            executor.execute(() -> accept(playerUuid, playerName, content));
        } catch (RejectedExecutionException ignored) {
            // stopping
        }
    }

    /**
     * Called by the player-only /sudo command. Returns false when the request
     * is refused (rate limit or full agent queue) so the command can tell the
     * player; authorization itself is still checked by AgentCore for this round.
     */
    public boolean offerSudo(UUID playerUuid, String playerName, String content) {
        if (closed || playerUuid == null || content == null || content.isBlank()) {
            return false;
        }
        received.incrementAndGet();
        direct.incrementAndGet();
        return submitDirect(playerUuid, playerName, "/sudo " + content.strip());
    }

    /** Package-private: detects @ mentions and either dispatches directly or offers a full-channel message. */
    void accept(UUID playerUuid, String playerName, String content) {
        if (closed || playerUuid == null || content == null) {
            return;
        }
        received.incrementAndGet();
        String stripped = stripBotMention(content, botNames);
        if (stripped != null) {
            direct.incrementAndGet();
            submitDirect(playerUuid, playerName, stripped);
            return;
        }
        if (content.isBlank()) {
            return;
        }
        full.incrementAndGet();
        fullMessageSink.accept(new GroupAtMessage(newMessageId(), AgentRequest.GAME_GROUP_ID,
                playerUuid.toString(), cleanName(playerName), content,
                Long.toString(System.currentTimeMillis())));
    }

    public Stats stats() {
        return new Stats(received.get(), direct.get(), full.get(), rateLimited.get(), queueDropped.get());
    }

    public void close() {
        closed = true;
        executor.shutdownNow();
    }

    private boolean submitDirect(UUID playerUuid, String playerName, String content) {
        String member = playerUuid.toString();
        String userKey = AgentRequest.GAME_GROUP_ID + "|" + member;
        if (!rateLimiter.tryAcquire(userKey, AgentRequest.GAME_GROUP_ID, System.nanoTime())) {
            rateLimited.incrementAndGet();
            DetailedLog.event("drop", "group=" + AgentRequest.GAME_GROUP_ID + " member=" + member
                    + " source=game reason=rate limited");
            return false;
        }
        GroupAtMessage message = new GroupAtMessage(newMessageId(), AgentRequest.GAME_GROUP_ID,
                member, cleanName(playerName), content, Long.toString(System.currentTimeMillis()));
        boolean accepted;
        try {
            accepted = directActivator.test(message);
        } catch (RuntimeException e) {
            accepted = false;
            LOGGER.warn("MCAgent game chat direct dispatch failed: {}", e.toString());
        }
        if (!accepted) {
            queueDropped.incrementAndGet();
        }
        return accepted;
    }

    /**
     * Returns the message with every {@code @<botName>} mention removed, or null
     * when the message does not mention the bot. Names are matched longest first
     * and case-insensitively; a mention may be followed by CJK text but not by
     * an ASCII letter, digit or underscore (so {@code @MCAgent2} is not a match).
     */
    static String stripBotMention(String content, List<String> names) {
        if (content == null || content.isEmpty() || names == null || names.isEmpty()) {
            return null;
        }
        StringBuilder result = new StringBuilder(content.length());
        boolean found = false;
        int index = 0;
        while (index < content.length()) {
            char current = content.charAt(index);
            if (current != '@') {
                result.append(current);
                index++;
                continue;
            }
            String matched = null;
            for (String name : names) {
                int end = index + 1 + name.length();
                if (end <= content.length()
                        && content.regionMatches(true, index + 1, name, 0, name.length())
                        && (end == content.length() || !isAsciiNameChar(content.charAt(end)))) {
                    matched = name;
                    break;
                }
            }
            if (matched == null) {
                result.append(current);
                index++;
            } else {
                found = true;
                index += 1 + matched.length();
            }
        }
        return found ? result.toString().trim() : null;
    }

    private static boolean isAsciiNameChar(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                || (c >= '0' && c <= '9') || c == '_';
    }

    private static String cleanName(String playerName) {
        String cleaned = TextSanitizer.cleanInput(playerName, 40);
        return cleaned.isBlank() ? "玩家" : cleaned;
    }

    private static String newMessageId() {
        return "game-" + UUID.randomUUID();
    }
}
