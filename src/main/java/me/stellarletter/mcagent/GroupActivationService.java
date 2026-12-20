package me.stellarletter.mcagent;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Predicate;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Receives full-channel messages (QQ full-group messages or, with the game
 * flag, in-game chat) on its own single thread, stores them, and (when
 * configured) periodically asks the model which new messages mention the bot.
 * Each hit becomes one proactive agent round via the server-side activator
 * (which enforces allowlist/rate limits and the worker queue).
 *
 * <p>The judge runs without tools and only returns message ids; LLM or parse
 * failures never trigger a round. {@code accept}/{@code flush} are
 * package-private so tests can drive them synchronously.</p>
 */
public final class GroupActivationService {
    private static final Logger LOGGER = LoggerFactory.getLogger("MCAgent");
    static final int CONTEXT_MESSAGES = 12;
    static final int MAX_BATCH_MESSAGES = 50;
    private static final int MAX_CONTENT_CODE_POINTS = 500;

    public record Stats(long received, long stored, long judgeCalls, long judgeFailures, long triggered) {
    }

    private final MCAgentConfig.Llm llm;
    private final MCAgentConfig.GroupMessages.Activation config;
    private final GroupMessageStore store;
    private final AgentModel model;
    private final Predicate<String> handledAsAt;
    private final Predicate<GroupAtMessage> activator;
    private final List<String> botNames;
    private final boolean game;
    private final boolean activationEnabled;
    private final ScheduledExecutorService executor;
    private final Map<String, List<GroupAtMessage>> pending = new HashMap<>();
    private final Set<String> activatedIds = new HashSet<>();
    private final Map<String, Long> lastActivationByGroup = new HashMap<>();
    private final AtomicLong received = new AtomicLong();
    private final AtomicLong stored = new AtomicLong();
    private final AtomicLong judgeCalls = new AtomicLong();
    private final AtomicLong judgeFailures = new AtomicLong();
    private final AtomicLong triggered = new AtomicLong();
    private volatile boolean closed;

    public GroupActivationService(MCAgentConfig.Llm llm, MCAgentConfig.GroupMessages.Activation config,
                                  GroupMessageStore store, AgentModel model,
                                  Predicate<String> handledAsAt,
                                  Predicate<GroupAtMessage> activator,
                                  List<String> botNames, boolean game) {
        this.llm = llm;
        this.config = config;
        this.store = store;
        this.model = model;
        this.handledAsAt = handledAsAt == null ? id -> false : handledAsAt;
        this.activator = activator == null ? message -> false : activator;
        this.botNames = botNames == null || botNames.isEmpty()
                ? List.of("MCAgent") : List.copyOf(botNames);
        this.game = game;
        this.activationEnabled = config != null && config.enabled;
        this.executor = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, game ? "MCAgent-GameMessages" : "MCAgent-GroupMessages");
            thread.setDaemon(true);
            thread.setPriority(Thread.MIN_PRIORITY);
            return thread;
        });
        if (activationEnabled) {
            long seconds = Math.max(1, config.batchSeconds);
            executor.scheduleAtFixedRate(this::flush, seconds, seconds, TimeUnit.SECONDS);
        }
    }

    /** Called from the gateway callback thread; never blocks on file I/O or the model. */
    public void offer(GroupAtMessage message) {
        if (closed || message == null) {
            return;
        }
        try {
            executor.execute(() -> accept(message));
        } catch (RejectedExecutionException ignored) {
            // stopping
        }
    }

    /** Package-private: stores one message and buffers it for mention judging. */
    void accept(GroupAtMessage message) {
        if (closed || message == null) {
            return;
        }
        received.incrementAndGet();
        boolean added = store.add(message, System.currentTimeMillis());
        if (!added) {
            return;
        }
        stored.incrementAndGet();
        if (!activationEnabled || message.displayText().isBlank()) {
            return;
        }
        List<GroupAtMessage> batch = pending.computeIfAbsent(message.groupOpenId(), key -> new ArrayList<>());
        batch.add(message);
        if (batch.size() > MAX_BATCH_MESSAGES) {
            GroupAtMessage dropped = batch.remove(0);
            DetailedLog.event("full-message-overflow", "message=" + dropped.id()
                    + " reason=judge batch limit " + MAX_BATCH_MESSAGES);
        }
    }

    /** Package-private: judges all buffered messages and starts proactive rounds. */
    void flush() {
        if (closed || !activationEnabled || pending.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        Map<String, List<GroupAtMessage>> batches = new LinkedHashMap<>(pending);
        pending.clear();
        for (Map.Entry<String, List<GroupAtMessage>> entry : batches.entrySet()) {
            try {
                judgeAndActivate(entry.getKey(), entry.getValue(), now);
            } catch (RuntimeException e) {
                judgeFailures.incrementAndGet();
                LOGGER.warn("MCAgent mention judge batch failed: {}", e.toString());
                DetailedLog.event("mention-judge-error", "error=" + e);
            }
        }
    }

    public Stats stats() {
        return new Stats(received.get(), stored.get(), judgeCalls.get(), judgeFailures.get(), triggered.get());
    }

    public boolean activationEnabled() {
        return activationEnabled;
    }

    public void close() {
        closed = true;
        executor.shutdownNow();
    }

    private void judgeAndActivate(String groupOpenId, List<GroupAtMessage> batch, long now) {
        List<GroupAtMessage> candidates = new ArrayList<>();
        for (GroupAtMessage message : batch) {
            if (message.groupOpenId().equals(groupOpenId)
                    && !message.displayText().isBlank()
                    && !handledAsAt.test(message.id())) {
                candidates.add(message);
            }
        }
        if (candidates.isEmpty()) {
            return;
        }
        List<JsonObject> messages = judgeMessages(groupOpenId, candidates);
        judgeCalls.incrementAndGet();
        ModelTurn turn;
        try {
            turn = model.complete(messages, List.of(),
                    Duration.ofSeconds(Math.max(5, llm == null ? 20 : llm.timeoutSeconds)));
        } catch (Exception e) {
            judgeFailures.incrementAndGet();
            LOGGER.warn("MCAgent mention judge failed for one group batch: {}", e.toString());
            DetailedLog.event("mention-judge-error", "batchSize=" + candidates.size() + " error=" + e);
            return;
        }
        if (turn == null || turn.hasToolCalls()) {
            judgeFailures.incrementAndGet();
            DetailedLog.event("mention-judge-error", "batchSize=" + candidates.size()
                    + " reason=" + (turn == null ? "null turn" : "unexpected tool call"));
            return;
        }
        Set<String> ids = parseIds(turn.content());
        if (ids == null) {
            judgeFailures.incrementAndGet();
            DetailedLog.event("mention-judge-error", "batchSize=" + candidates.size()
                    + " reason=unparseable output content=" + DetailedLog.clip(turn.content(), 500));
            return;
        }
        DetailedLog.event("mention-judge-result", "batchSize=" + candidates.size() + " ids=" + ids);

        for (GroupAtMessage message : candidates) {
            if (!ids.contains(message.id())) {
                continue;
            }
            if (activatedIds.contains(message.id())) {
                continue;
            }
            Long last = lastActivationByGroup.get(groupOpenId);
            if (last != null && now - last < config.cooldownSeconds * 1000L) {
                DetailedLog.event("proactive-skip", "message=" + message.id() + " reason=group cooldown");
                continue;
            }
            if (!activator.test(message)) {
                DetailedLog.event("proactive-skip", "message=" + message.id()
                        + " reason=not accepted (rate limit, group or queue)");
                continue;
            }
            activatedIds.add(message.id());
            lastActivationByGroup.put(groupOpenId, now);
            triggered.incrementAndGet();
            DetailedLog.event("proactive-trigger", "message=" + message.id() + " group=" + groupOpenId);
        }
        if (activatedIds.size() > 8192) {
            activatedIds.clear();
        }
    }

    private List<JsonObject> judgeMessages(String groupOpenId, List<GroupAtMessage> candidates) {
        Set<String> newIds = new HashSet<>();
        for (GroupAtMessage message : candidates) {
            newIds.add(message.id());
        }
        List<GroupMessageStore.Entry> recent = store.recent(groupOpenId,
                CONTEXT_MESSAGES + candidates.size());
        Set<String> included = new HashSet<>();
        JsonArray rows = new JsonArray();
        for (GroupMessageStore.Entry entry : recent) {
            boolean isNew = newIds.contains(entry.id());
            rows.add(judgeRow(entry.id(), entry.nickname(),
                    TextSanitizer.truncateCodePoints(entry.content(), MAX_CONTENT_CODE_POINTS), isNew));
            included.add(entry.id());
        }
        // A burst larger than the rolling store could have evicted some candidates;
        // keep them visible to the judge so their ids can still be returned.
        for (GroupAtMessage message : candidates) {
            if (included.add(message.id())) {
                rows.add(judgeRow(message.id(), message.nickname(),
                        TextSanitizer.truncateCodePoints(message.displayText(), MAX_CONTENT_CODE_POINTS), true));
            }
        }

        String names = String.join("、", botNames);
        String rules;
        if (game) {
            rules = "你是 Minecraft 游戏内聊天的注意力判断器，只做分类，不回答问题。\n"
                    + "这台机器人在游戏里的称呼：" + names + "。\n"
                    + "下面是一批游戏内聊天消息：new=true 是本次要判断的新消息，new=false 只是上下文。"
                    + "请找出 new=true 的消息里，哪些是在点名、称呼或明确对这台机器人说话"
                    + "（叫它的称呼/别名，或用“机器人/助手”等明确指代它并希望它回应）。\n"
                    + "注意：\n"
                    + "1. 直接以 @ 加机器人称呼开头的消息已由系统单独处理，不会出现在这里；不要把普通玩家名当作机器人。\n"
                    + "2. 只是讨论机器人相关话题、没有对它说话，或者玩家之间提到它的名字但明显不是在叫它，不算。\n"
                    + "3. 拿不准就不算。\n"
                    + "只输出 JSON：{\"ids\":[\"消息id\"]}；没有就输出 {\"ids\":[]}。不要输出其他内容。";
        } else {
            rules = "你是 QQ 群聊的注意力判断器，只做分类，不回答问题。\n"
                    + "这台 QQ 机器人在群里的称呼：" + names + "。\n"
                    + "下面是一批群消息：new=true 是本次要判断的新消息，new=false 只是上下文。"
                    + "请找出 new=true 的消息里，哪些是在点名、称呼或明确对这台机器人说话"
                    + "（叫它的称呼/别名，或用“机器人/助手”等明确指代它并希望它回应）。\n"
                    + "注意：\n"
                    + "1. 形如 <@...> 的标签是 @ 其他群成员；@ 机器人由平台单独作为 GROUP_AT_MESSAGE_CREATE 事件处理，"
                    + "这里不会出现，不要把标签当作机器人。\n"
                    + "2. 只是讨论机器人相关话题、没有对它说话，或者群友之间提到它的名字但明显不是在叫它，不算。\n"
                    + "3. 拿不准就不算。\n"
                    + "只输出 JSON：{\"ids\":[\"消息id\"]}；没有就输出 {\"ids\":[]}。不要输出其他内容。";
        }
        JsonObject system = new JsonObject();
        system.addProperty("role", "system");
        system.addProperty("content", rules);
        JsonObject user = new JsonObject();
        user.addProperty("role", "user");
        user.addProperty("content", rows.toString());
        return List.of(system, user);
    }

    private static JsonObject judgeRow(String id, String nickname, String content, boolean isNew) {
        JsonObject row = new JsonObject();
        row.addProperty("id", id);
        row.addProperty("nickname", TextSanitizer.cleanInput(nickname, 40));
        row.addProperty("content", content == null ? "" : content);
        row.addProperty("new", isNew);
        return row;
    }

    /** Parses {"ids":[...]} (also tolerates a bare array or code fences); null when unusable. */
    static Set<String> parseIds(String content) {
        if (content == null || content.isBlank()) {
            return null;
        }
        String text = content.trim();
        if (text.startsWith("```")) {
            int start = text.indexOf('\n');
            int end = text.lastIndexOf("```");
            if (start > 0 && end > start) {
                text = text.substring(start + 1, end).trim();
            }
        }
        Set<String> ids = parseIdsExact(text);
        if (ids != null) {
            return ids;
        }
        int start = text.indexOf('{');
        int end = text.lastIndexOf('}');
        if (start >= 0 && end > start) {
            return parseIdsExact(text.substring(start, end + 1));
        }
        return null;
    }

    private static Set<String> parseIdsExact(String text) {
        try {
            JsonElement element = JsonParser.parseString(text);
            Set<String> ids = new HashSet<>();
            if (element.isJsonObject()) {
                JsonElement list = element.getAsJsonObject().get("ids");
                if (list == null || !list.isJsonArray()) {
                    return null;
                }
                collectIds(list.getAsJsonArray(), ids);
                return ids;
            }
            if (element.isJsonArray()) {
                collectIds(element.getAsJsonArray(), ids);
                return ids;
            }
            return null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static void collectIds(JsonArray array, Set<String> ids) {
        for (JsonElement item : array) {
            if (item.isJsonPrimitive() && item.getAsJsonPrimitive().isString()) {
                String id = item.getAsString();
                if (!id.isBlank()) {
                    ids.add(id);
                }
            }
        }
    }
}
