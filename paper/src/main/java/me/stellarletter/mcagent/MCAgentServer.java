package me.stellarletter.mcagent;

import java.net.http.HttpClient;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;

/**
 * Stable controller around one reloadable {@link Runtime}. Server and model
 * work never share a thread: gateway callbacks enqueue, the single agent
 * worker runs the loop, and game-state tools run on the Paper global region
 * (main) thread through the global region scheduler.
 */
public final class MCAgentServer {
    private static final Logger LOGGER = LoggerFactory.getLogger("MCAgent");
    private static volatile MCAgentServer INSTANCE;

    private final MCAgentPlugin plugin;
    private final Path serverDir;
    /** The plugin data folder ({@code plugins/MCAgent}): config file and all MCAgent data. */
    private final Path dataDir;
    private final long serverStartedAtMillis = System.currentTimeMillis();
    private final ExecutorService lifecycleExecutor;
    private final Set<String> discoveredGroups = ConcurrentHashMap.newKeySet();
    private final Set<String> warnedGroups = ConcurrentHashMap.newKeySet();
    private final ConcurrentHashMap<String, Long> seenMessages = new ConcurrentHashMap<>();
    private final AtomicLong rateLimited = new AtomicLong();
    private final AtomicLong queueDropped = new AtomicLong();
    private final AtomicLong reloads = new AtomicLong();
    private final AtomicBoolean reloadQueued = new AtomicBoolean();
    private volatile Runtime runtime;
    private volatile MCAgentConfig loadedConfig;
    private volatile String lifecycleStatus = "not started";
    private volatile boolean stopped;

    private MCAgentServer(MCAgentPlugin plugin) {
        this.plugin = plugin;
        this.dataDir = plugin.getDataFolder().toPath().toAbsolutePath().normalize();
        this.serverDir = serverDirectory(dataDir);
        this.lifecycleExecutor = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "MCAgent-Lifecycle");
            thread.setDaemon(true);
            return thread;
        });
    }

    public static void bootstrap(MCAgentPlugin plugin) {
        if (INSTANCE != null) {
            LOGGER.warn("MCAgent is already initialized; ignoring duplicate plugin enable");
            return;
        }
        MCAgentServer instance = new MCAgentServer(plugin);
        INSTANCE = instance;
        instance.submitReload("startup");
    }

    /** The server root that owns {@code logs/} and {@code plugins/}: {@code <root>/plugins/MCAgent} -> {@code <root>}. */
    private static Path serverDirectory(Path dataFolder) {
        Path plugins = dataFolder.getParent();
        Path root = plugins == null ? null : plugins.getParent();
        if (root == null) {
            throw new IllegalStateException("cannot resolve the server directory from " + dataFolder);
        }
        return root;
    }

    /** The data folder as shown in command output, relative to the server root. */
    private String dataDirDisplay() {
        return serverDir.relativize(dataDir).toString().replace('\\', '/');
    }

    public static MCAgentServer get() {
        return INSTANCE;
    }

    /**
     * Paper keeps all MCAgent files flat in {@code plugins/MCAgent}. The shared default
     * {@code mcagent/workspace} is relative to Fabric's {@code config/}, so map it to the
     * equivalent directory under the Paper data folder.
     */
    static void applyDataFolderDefaults(MCAgentConfig config) {
        if ("mcagent/workspace".equals(config.agent.workspace.rootDir)) {
            config.agent.workspace.rootDir = "workspace";
        }
    }

    /** Queue a config reload + gateway reconnect without blocking the server thread. */
    public static void requestReload() {
        MCAgentServer instance = INSTANCE;
        if (instance != null) {
            instance.submitReload("command");
        }
    }

    public static void stop() {
        MCAgentServer instance = INSTANCE;
        INSTANCE = null;
        if (instance != null) {
            instance.shutdown();
        }
    }

    private void submitReload(String reason) {
        if (stopped) {
            return;
        }
        if (!reloadQueued.compareAndSet(false, true)) {
            LOGGER.info("MCAgent reload already queued/running; ignoring {}", reason);
            return;
        }
        try {
            lifecycleExecutor.execute(() -> {
                try {
                    reloadNow(reason);
                } catch (Throwable t) {
                    lifecycleStatus = "reload failed: " + t;
                    LOGGER.error("MCAgent reload failed: {}", t.toString());
                } finally {
                    reloadQueued.set(false);
                }
            });
        } catch (RejectedExecutionException e) {
            reloadQueued.set(false);
        }
    }

    private synchronized void reloadNow(String reason) {
        if (stopped) {
            return;
        }
        lifecycleStatus = "reloading (" + reason + ")";
        MCAgentConfig newConfig;
        MCAgentPrompts.Content newPrompts;
        try {
            newConfig = MCAgentConfig.load(dataDir);
            newPrompts = MCAgentPrompts.load(dataDir);
        } catch (Exception e) {
            // Keep the old runtime: a typo in the config/prompt files should not take the bot offline.
            lifecycleStatus = (runtime == null ? "start failed: " : "reload failed (kept old): ") + e.getMessage();
            LOGGER.error("MCAgent reload config/prompt load failed; keeping old runtime: {}", e.toString());
            DetailedLog.event("lifecycle", "reload failed reason=" + reason + " error=" + e);
            return;
        }
        applyDataFolderDefaults(newConfig);
        loadedConfig = newConfig;
        DetailedLog.configure(
                serverDir.resolve(newConfig.agent.detailedLogFile),
                newConfig.enabled && newConfig.agent.detailedLog);
        DetailedLog.event("lifecycle", "reload reason=" + reason
                + " enabled=" + newConfig.enabled
                + " model=" + newConfig.llm.model
                + " baseUrl=" + newConfig.llm.baseUrl
                + " maxOutputTokens=" + newConfig.llm.maxOutputTokens
                + " disableThinking=" + newConfig.llm.disableThinking
                + " reasoningEffort=" + newConfig.llm.reasoningEffort
                + " maxReplyCodePoints=" + newConfig.llm.maxReplyCodePoints
                + " timeoutSeconds=" + newConfig.llm.timeoutSeconds
                + " maxSteps=" + newConfig.agent.maxSteps
                + " maxToolCalls=" + newConfig.agent.maxToolCalls
                + " requestTimeoutSeconds=" + newConfig.agent.requestTimeoutSeconds
                + " toolTimeoutSeconds=" + newConfig.agent.toolTimeoutSeconds
                + " tools=" + newConfig.agent.tools.get_server_status + "," + newConfig.agent.tools.list_players
                + "," + newConfig.agent.tools.execute_game_command + "," + newConfig.agent.tools.request_qq_auth
                + "," + newConfig.agent.tools.request_qq_bind
                + "," + newConfig.agent.tools.workspace
                + " knowledge=" + newConfig.agent.knowledge.enabled
                + " memory=" + newConfig.agent.memory.enabled
                + " memoryGroup=" + newConfig.agent.memory.group.enabled
                + " memorySessionPersist=" + newConfig.agent.memory.session.persist
                + " memoryBackground=" + newConfig.agent.memory.background.enabled
                + " groupMessages=" + newConfig.groupMessages.enabled
                + " groupMessagesMax=" + newConfig.groupMessages.maxMessages
                + " activation=" + newConfig.groupMessages.activation.enabled
                + " gameChat=" + newConfig.gameChat.enabled
                + " botNames=" + newConfig.botNames
                + " detailedLog=" + newConfig.agent.detailedLog
                + " detailedLogFile=" + newConfig.agent.detailedLogFile);
        if (newConfig.groupMessages.activation.enabled
                && !newConfig.groupMessages.enabled && !newConfig.gameChat.enabled) {
            LOGGER.warn("MCAgent groupMessages.activation.enabled=true but both groupMessages and gameChat are disabled; "
                    + "proactive activation is inactive");
        }

        if (!newConfig.enabled) {
            stopOldRuntime();
            lifecycleStatus = "disabled (enabled=false)";
            LOGGER.info("MCAgent is disabled in {}/{}", dataDirDisplay(), MCAgentConfig.FILE_NAME);
            DetailedLog.event("lifecycle", "disabled (enabled=false)");
            return;
        }
        if (newConfig.appId.isBlank() || newConfig.appSecret.isBlank()) {
            stopOldRuntime();
            lifecycleStatus = "missing appId/appSecret";
            LOGGER.error("MCAgent enabled but appId/appSecret are empty; nothing connected");
            DetailedLog.event("lifecycle", "missing appId/appSecret; nothing connected");
            return;
        }

        Runtime next;
        try {
            next = new Runtime(newConfig, newPrompts);
        } catch (Exception e) {
            lifecycleStatus = (runtime == null ? "start failed: " : "reload failed (kept old): ") + e;
            LOGGER.error("MCAgent runtime construction failed; keeping old runtime: {}", e.toString());
            DetailedLog.event("lifecycle", "runtime construction failed: " + e + "\n" + DetailedLog.stackTrace(e));
            return;
        }

        Runtime old = runtime;
        if (old != null) {
            runtime = null;
            old.stop();
            try {
                // abort() is asynchronous; give the old gateway a moment to release the bot session.
                Thread.sleep(300L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        if (stopped) {
            next.stop();
            return;
        }
        runtime = next;
        if (stopped) {
            runtime = null;
            next.stop();
            return;
        }
        try {
            next.start();
        } catch (Exception e) {
            runtime = null;
            next.stop();
            lifecycleStatus = "start failed: " + e;
            LOGGER.error("MCAgent runtime start failed: {}", e.toString());
            return;
        }
        if (stopped) {
            runtime = null;
            next.stop();
            return;
        }
        lifecycleStatus = "running";
        reloads.incrementAndGet();
        LOGGER.info("MCAgent started: LLM model={} @ {}, tools={}, allowed groups={}",
                newConfig.llm.model, newConfig.llm.baseUrl, next.tools.names(),
                newConfig.allowedGroupOpenIds.isEmpty() ? "ANY (discovery mode)" : newConfig.allowedGroupOpenIds.size());
        DetailedLog.event("lifecycle", "started llm=" + newConfig.llm.model + " tools=" + next.tools.names()
                + " allowedGroups=" + (newConfig.allowedGroupOpenIds.isEmpty() ? "ANY" : newConfig.allowedGroupOpenIds.size()));
        if (newConfig.llm.apiKey.isBlank()) {
            LOGGER.warn("MCAgent 未配置 LLM API key（llmKeyConfigured=false）：发往 {} 的请求不会携带 Authorization 头，"
                            + "需要鉴权的服务会失败。请在 {}/{} 中填写 llm.apiKey，或设置环境变量"
                            + " MCAGENT_LLM_API_KEY / DEEPSEEK_API_KEY。",
                    newConfig.llm.baseUrl, dataDirDisplay(), MCAgentConfig.FILE_NAME);
        }
    }

    private void stopOldRuntime() {
        Runtime old = runtime;
        runtime = null;
        if (old != null) {
            old.stop();
        }
    }

    private void shutdown() {
        stopped = true;
        lifecycleStatus = "stopped";
        stopOldRuntime();
        lifecycleExecutor.shutdownNow();
        LOGGER.info("MCAgent stopped");
    }

    /** Called from the Paper chat event thread; only enqueues. */
    public static void onGameChat(UUID playerUuid, String playerName, String content) {
        MCAgentServer instance = INSTANCE;
        if (instance != null) {
            instance.handleGameChat(playerUuid, playerName, content);
        }
    }

    private void handleGameChat(UUID playerUuid, String playerName, String content) {
        Runtime rt = runtime;
        if (rt == null || !rt.active.get() || rt.gameChat == null) {
            return;
        }
        rt.gameChat.offer(playerUuid, playerName, content);
    }

    /**
     * Called by the player-only /sudo command. Returns null when the request was
     * queued, otherwise the user-facing reason it was refused.
     */
    public static String requestGameSudo(UUID playerUuid, String playerName, String content) {
        MCAgentServer instance = INSTANCE;
        if (instance == null) {
            return "MCAgent 游戏内聊天未启用或未运行";
        }
        Runtime rt = instance.runtime;
        if (rt == null || !rt.active.get() || rt.gameChat == null) {
            return "MCAgent 游戏内聊天未启用或未运行";
        }
        if (gameRole(rt.bindStore, rt.authStore, playerUuid) == null) {
            return "只有绑定到已认证服主/管理员 QQ 账号的游戏账号才能使用 /sudo";
        }
        if (content == null || content.isBlank()) {
            return "用法：/sudo <请求内容>";
        }
        return rt.gameChat.offerSudo(playerUuid, playerName, content)
                ? null : "请求过于频繁或队列已满，请稍后再试";
    }

    private static QQAuthRole gameRole(QQBindStore bindStore, QQAuthStore authStore, UUID playerUuid) {
        QQBindStore.Binding binding = bindStore.bindingForPlayer(playerUuid);
        return binding == null ? null : authStore.roleFor(binding.groupOpenId(), binding.memberOpenId());
    }

    private static QQAuthRole gameRoleForMember(QQBindStore bindStore, QQAuthStore authStore, String memberOpenId) {
        if (memberOpenId == null || memberOpenId.isBlank()) {
            return null;
        }
        try {
            return gameRole(bindStore, authStore, UUID.fromString(memberOpenId));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static List<QQBindStore.Binding> gameBindings(QQBindStore bindStore, String memberOpenId) {
        if (memberOpenId == null || memberOpenId.isBlank()) {
            return List.of();
        }
        try {
            QQBindStore.Binding binding = bindStore.bindingForPlayer(UUID.fromString(memberOpenId));
            return binding == null ? List.of() : List.of(binding);
        } catch (IllegalArgumentException e) {
            return List.of();
        }
    }

    /** Queues one direct in-game round after GameChatService has applied the rate limit. */
    private boolean onGameDirect(Runtime source, GroupAtMessage message) {
        if (source != runtime || !source.active.get()) {
            return false;
        }
        try {
            DetailedLog.event("queue", "message=" + message.id() + " group=" + message.groupOpenId()
                    + " member=" + message.memberOpenId() + " source=game");
            source.agentExecutor.execute(() -> source.agentCore.handle(message));
            return true;
        } catch (RejectedExecutionException e) {
            queueDropped.incrementAndGet();
            LOGGER.warn("MCAgent worker queue is full; dropping game chat message {}", message.id());
            DetailedLog.event("drop", "message=" + message.id() + " source=game reason=worker queue full");
            return false;
        }
    }

    /** Queues one LLM-activated in-game round; rate-limited like a QQ proactive activation. */
    private boolean onGameActivation(Runtime source, GroupAtMessage message) {
        if (source != runtime || !source.active.get() || source.gameActivation == null) {
            return false;
        }
        String userKey = message.groupOpenId() + "|" + message.memberOpenId();
        if (!source.rateLimiter.tryAcquire(userKey, message.groupOpenId(), System.nanoTime())) {
            rateLimited.incrementAndGet();
            DetailedLog.event("drop", "message=" + message.id() + " group=" + message.groupOpenId()
                    + " member=" + message.memberOpenId() + " source=game reason=rate limited (proactive)");
            return false;
        }
        try {
            DetailedLog.event("queue", "message=" + message.id() + " group=" + message.groupOpenId()
                    + " member=" + message.memberOpenId() + " source=game proactive=true");
            source.agentExecutor.execute(() -> source.agentCore.handleProactive(message));
            return true;
        } catch (RejectedExecutionException e) {
            queueDropped.incrementAndGet();
            LOGGER.warn("MCAgent worker queue is full; dropping game proactive message {}", message.id());
            DetailedLog.event("drop", "message=" + message.id() + " source=game reason=worker queue full (proactive)");
            return false;
        }
    }

    /** Schedules an in-game systemic chat line on the global region (main) thread. */
    private void broadcastGameMessage(String botName, String text) {
        try {
            plugin.getServer().getGlobalRegionScheduler().execute(plugin, () -> {
                if (!plugin.isEnabled()) {
                    return;
                }
                Component line = Component.text("[" + botName + "] " + text);
                for (Player player : plugin.getServer().getOnlinePlayers()) {
                    player.sendMessage(line);
                }
                plugin.getServer().getConsoleSender().sendMessage(line);
            });
        } catch (RuntimeException e) {
            LOGGER.warn("MCAgent could not queue an in-game reply: {}", e.toString());
        }
    }

    private void onGroupAt(Runtime source, GroupAtMessage message) {
        if (source != runtime || !source.active.get()) {
            return;
        }
        boolean allowed = source.config.allowedGroupOpenIds.isEmpty()
                || source.config.allowedGroupOpenIds.contains(message.groupOpenId());
        if (!allowed) {
            if (warnedGroups.add(message.groupOpenId())) {
                LOGGER.info("MCAgent ignores group {}: not in allowedGroupOpenIds", message.groupOpenId());
            }
            DetailedLog.event("drop", "message=" + message.id() + " group=" + message.groupOpenId()
                    + " reason=group not allowed");
            return;
        }
        if (discoveredGroups.add(message.groupOpenId())) {
            LOGGER.info("MCAgent discovered group_openid={} (add it to allowedGroupOpenIds after verification)",
                    message.groupOpenId());
        }

        long now = System.currentTimeMillis();
        if (seenMessages.size() > 4096) {
            long cutoff = now - 10 * 60_000L;
            seenMessages.entrySet().removeIf(entry -> entry.getValue() < cutoff);
        }
        if (seenMessages.putIfAbsent(message.id(), now) != null) {
            DetailedLog.event("drop", "message=" + message.id() + " reason=duplicate delivery");
            return; // the same group message can be pushed more than once
        }

        String userKey = message.groupOpenId() + "|" + message.memberOpenId();
        if (!source.rateLimiter.tryAcquire(userKey, message.groupOpenId(), System.nanoTime())) {
            rateLimited.incrementAndGet();
            DetailedLog.event("drop", "message=" + message.id() + " group=" + message.groupOpenId()
                    + " member=" + message.memberOpenId() + " reason=rate limited");
            return;
        }

        try {
            DetailedLog.event("queue", "message=" + message.id() + " group=" + message.groupOpenId()
                    + " member=" + message.memberOpenId());
            source.agentExecutor.execute(() -> source.agentCore.handle(message));
        } catch (RejectedExecutionException e) {
            queueDropped.incrementAndGet();
            LOGGER.warn("MCAgent worker queue is full; dropping message {}", message.id());
            DetailedLog.event("drop", "message=" + message.id() + " reason=worker queue full");
        }
    }

    /** True when the message id already arrived (or is arriving) as GROUP_AT_MESSAGE_CREATE. */
    private boolean wasHandledAsAt(String messageId) {
        return seenMessages.containsKey(messageId);
    }

    /**
     * Full-group message (GROUP_MESSAGE_CREATE): store it and, when configured,
     * buffer it for LLM mention judging. {@code @} replies still come through
     * {@link #onGroupAt}; this path never sends anything by itself.
     */
    private void onFullMessage(Runtime source, GroupAtMessage message) {
        if (source != runtime || !source.active.get() || source.groupActivation == null) {
            return;
        }
        boolean allowed = source.config.allowedGroupOpenIds.isEmpty()
                || source.config.allowedGroupOpenIds.contains(message.groupOpenId());
        if (!allowed) {
            if (warnedGroups.add(message.groupOpenId())) {
                LOGGER.info("MCAgent ignores group {}: not in allowedGroupOpenIds", message.groupOpenId());
            }
            DetailedLog.event("drop", "message=" + message.id() + " group=" + message.groupOpenId()
                    + " reason=group not allowed (full message)");
            return;
        }
        if (discoveredGroups.add(message.groupOpenId())) {
            LOGGER.info("MCAgent discovered group_openid={} (add it to allowedGroupOpenIds after verification)",
                    message.groupOpenId());
        }
        source.groupActivation.offer(message);
    }

    /**
     * Called by the activation service after the LLM judged a full-group message
     * as mentioning the bot. Applies the same allowlist, rate limiter and worker
     * queue as an {@code @} message, then runs a proactive round that never carries sudo.
     */
    private boolean onActivation(Runtime source, GroupAtMessage message) {
        if (source != runtime || !source.active.get()) {
            return false;
        }
        boolean allowed = source.config.allowedGroupOpenIds.isEmpty()
                || source.config.allowedGroupOpenIds.contains(message.groupOpenId());
        if (!allowed) {
            return false;
        }
        String userKey = message.groupOpenId() + "|" + message.memberOpenId();
        if (!source.rateLimiter.tryAcquire(userKey, message.groupOpenId(), System.nanoTime())) {
            rateLimited.incrementAndGet();
            DetailedLog.event("drop", "message=" + message.id() + " group=" + message.groupOpenId()
                    + " member=" + message.memberOpenId() + " reason=rate limited (proactive)");
            return false;
        }
        try {
            DetailedLog.event("queue", "message=" + message.id() + " group=" + message.groupOpenId()
                    + " member=" + message.memberOpenId() + " proactive=true");
            source.agentExecutor.execute(() -> source.agentCore.handleProactive(message));
            return true;
        } catch (RejectedExecutionException e) {
            queueDropped.incrementAndGet();
            LOGGER.warn("MCAgent worker queue is full; dropping proactive message {}", message.id());
            DetailedLog.event("drop", "message=" + message.id() + " reason=worker queue full (proactive)");
            return false;
        }
    }

    private void onGroupEvent(Runtime source, String groupOpenId, String eventType) {
        if (source != runtime) {
            return;
        }
        if (discoveredGroups.add(groupOpenId)) {
            LOGGER.info("MCAgent discovered group_openid={} via {}", groupOpenId, eventType);
        } else {
            LOGGER.info("MCAgent received {} for group {}", eventType, groupOpenId);
        }
    }

    public record AuthApprovalResult(boolean ok, String message) {
    }

    public record BindResult(boolean ok, String message) {
    }

    /** Called by the console-only /mcagent auth command. */
    public AuthApprovalResult approveAuth(String receipt, QQAuthRole role) {
        Runtime rt = runtime;
        if (rt == null) {
            return new AuthApprovalResult(false, "MCAgent 未运行，无法完成认证");
        }
        try {
            QQAuthStore.Approval approval = rt.authStore.approve(receipt, role);
            LOGGER.info("MCAgent authenticated QQ member {} in group {} as {}",
                    approval.memberOpenId(), approval.groupOpenId(), approval.role().id());
            String message = "已认证 QQ 用户「" + approval.nickname() + "」（群 " + approval.groupOpenId()
                    + "，成员 " + approval.memberOpenId() + "）为" + approval.role().label() + "。";
            if (approval.replaced()) {
                message += "（覆盖了原有认证）";
            }
            return new AuthApprovalResult(true, message);
        } catch (IllegalArgumentException | IllegalStateException e) {
            return new AuthApprovalResult(false, "认证失败：" + e.getMessage());
        }
    }

    /** Called by the in-game /mcagent bind command on behalf of the executing player. */
    public BindResult bindQQ(String receipt, UUID playerUuid, String playerName) {
        Runtime rt = runtime;
        if (rt == null) {
            return new BindResult(false, "MCAgent 未运行，无法完成绑定");
        }
        try {
            QQBindStore.Approval approval = rt.bindStore.bind(receipt, playerUuid, playerName);
            LOGGER.info("MCAgent bound Minecraft player {} ({}) to QQ member {} in group {}",
                    approval.playerName(), approval.playerUuid(),
                    approval.memberOpenId(), approval.groupOpenId());
            String message = "已将你的 Minecraft 账号「" + approval.playerName() + "」绑定到 QQ 用户「"
                    + approval.nickname() + "」（群 " + approval.groupOpenId()
                    + "，成员 " + approval.memberOpenId() + "）。";
            if (approval.replaced()) {
                message += "（覆盖了该游戏账号原有的 QQ 绑定）";
            }
            return new BindResult(true, message);
        } catch (IllegalArgumentException | IllegalStateException e) {
            return new BindResult(false, "绑定失败：" + e.getMessage());
        }
    }

    /** Summary for {@code /mcagent kb}. */
    public String knowledgeStatusText(boolean detail) {
        Runtime rt = runtime;
        if (rt == null) {
            return "MCAgent 未运行，无法查看知识库";
        }
        if (rt.knowledge == null) {
            return "知识库已禁用（config 中 agent.knowledge.enabled=false）";
        }
        KnowledgeBaseStore store = rt.knowledge;
        KnowledgeBaseStore.ReloadReport report = store.lastReport();
        StringBuilder text = new StringBuilder();
        text.append("bases=").append(report.bases())
                .append(" entries=").append(report.entries())
                .append(" warnings=").append(report.warnings().size())
                .append(" | requireReadBeforeCommand=").append(store.requireReadBeforeCommand())
                .append(" | dir=").append(dataDirDisplay()).append('/').append(KnowledgeBaseStore.DIR_NAME);
        for (KnowledgeBaseStore.Base base : store.bases()) {
            text.append("\n- ").append(base.id()).append("（").append(base.name()).append("，")
                    .append(base.role().name().toLowerCase()).append("，")
                    .append(base.entries().size()).append(" 条）");
            if (detail && !base.description().isBlank()) {
                text.append("：").append(base.description());
            }
        }
        if (detail) {
            int shown = 0;
            for (String warning : report.warnings()) {
                if (shown++ >= 8) {
                    text.append("\n  …其余警告见日志");
                    break;
                }
                text.append("\n  ! ").append(warning);
            }
        }
        return text.toString();
    }

    /** Queue a knowledge-only reload without reconnecting the QQ gateway. */
    public boolean requestKnowledgeReload() {
        Runtime rt = runtime;
        if (rt == null || rt.knowledge == null) {
            return false;
        }
        try {
            lifecycleExecutor.execute(() -> {
                if (rt != runtime || stopped) {
                    return;
                }
                KnowledgeBaseStore.ReloadReport report = rt.knowledge.reload();
                LOGGER.info("MCAgent knowledge reloaded by command: {}", report.summary());
            });
            return true;
        } catch (RejectedExecutionException e) {
            return false;
        }
    }

    /** Create a new empty knowledge base skeleton; the caller queues a reload. */
    public KnowledgeBaseStore.CreateResult createKnowledgeBase(String id, String name) {
        Runtime rt = runtime;
        if (rt == null) {
            return new KnowledgeBaseStore.CreateResult(false, "MCAgent 未运行，无法创建知识库");
        }
        if (rt.knowledge == null) {
            return new KnowledgeBaseStore.CreateResult(false, "知识库已禁用（agent.knowledge.enabled=false）");
        }
        KnowledgeBaseStore.CreateResult result = rt.knowledge.createBase(id, name);
        if (result.ok() && !requestKnowledgeReload()) {
            return new KnowledgeBaseStore.CreateResult(false, result.message() + "；但知识库重载未能排队");
        }
        return result;
    }

    /** Summary for {@code /mcagent memory}. */
    public String memoryStatusText(boolean detail) {
        Runtime rt = runtime;
        if (rt == null) {
            return "MCAgent 未运行，无法查看记忆";
        }
        if (rt.memory == null) {
            return "记忆已禁用（config 中 agent.memory.enabled=false）";
        }
        MemoryStore.Stats stats = rt.memory.stats();
        StringBuilder text = new StringBuilder();
        text.append("entries=").append(stats.total())
                .append(" (user=").append(stats.userEntries())
                .append(", group=").append(stats.groupEntries()).append(")")
                .append(" users=").append(stats.userScopes())
                .append(" groups=").append(stats.groups())
                .append(" | groupEnabled=").append(rt.config.agent.memory.group.enabled)
                .append(" sessionPersist=").append(rt.conversations.persisted())
                .append(" core=").append(rt.config.agent.memory.core.maxEntries)
                .append("/").append(rt.config.agent.memory.core.maxChars)
                .append(" background=").append(rt.config.agent.memory.background.enabled)
                .append(" | summaries=").append(rt.summaries == null ? 0 : rt.summaries.size())
                .append(" | sessions=").append(rt.conversations.size())
                .append(" | jobs=").append(rt.maintenance == null ? "off" : rt.maintenance.stats())
                .append(" | dir=").append(dataDirDisplay()).append('/').append(MemoryStore.DIR_NAME);
        if (!stats.lastError().isBlank()) {
            text.append(" | lastError=").append(stats.lastError());
        }
        if (detail) {
            int shown = 0;
            for (String warning : rt.memory.warnings()) {
                if (shown++ >= 8) {
                    text.append("\n  …其余警告见日志");
                    break;
                }
                text.append("\n  ! ").append(warning);
            }
        }
        return text.toString();
    }

    /** Lists all memory entries for the admin memory command. */
    public String memoryListText(String keyword, int limit) {
        Runtime rt = runtime;
        if (rt == null) {
            return "MCAgent 未运行，无法查看记忆";
        }
        if (rt.memory == null) {
            return "记忆已禁用（config 中 agent.memory.enabled=false）";
        }
        List<MemoryStore.Entry> list = rt.memory.listAll(keyword, limit);
        if (list.isEmpty()) {
            return keyword == null || keyword.isBlank() ? "没有记忆条目" : "没有匹配“" + keyword + "”的记忆";
        }
        StringBuilder text = new StringBuilder("记忆条目（最多显示 ").append(list.size())
                .append(" 条，共 ").append(rt.memory.size()).append(" 条）：");
        for (MemoryStore.Entry entry : list) {
            text.append("\n- [").append(entry.id()).append("][").append(entry.scope().id())
                    .append("][").append(entry.kind().label()).append("][重要度").append(entry.importance())
                    .append("] ").append(entry.text())
                    .append(" | group=").append(entry.groupId())
                    .append(" member=").append(entry.memberId())
                    .append(" | ").append(entry.updatedAt());
        }
        return text.toString();
    }

    public String memoryForgetText(String id) {
        Runtime rt = runtime;
        if (rt == null) {
            return "MCAgent 未运行，无法删除记忆";
        }
        if (rt.memory == null) {
            return "记忆已禁用（config 中 agent.memory.enabled=false）";
        }
        try {
            return rt.memory.forgetById(id) ? "已删除记忆 " + id : "记忆不存在：" + id;
        } catch (RuntimeException e) {
            return "删除记忆失败：" + e.getMessage();
        }
    }

    /**
     * Deletes all memories of one QQ identity (or of every QQ identity bound to a
     * Minecraft player name). Without {@code confirm} only reports the count.
     */
    public String memoryPurgeText(String target, boolean confirm) {
        Runtime rt = runtime;
        if (rt == null) {
            return "MCAgent 未运行，无法清理记忆";
        }
        if (rt.memory == null) {
            return "记忆已禁用（config 中 agent.memory.enabled=false）";
        }
        String raw = target == null ? "" : target.trim();
        if (raw.isBlank()) {
            return "用法：/mcagent memory purge <玩家名> 或 <groupOpenId>|<memberOpenId> [confirm]";
        }
        List<String[]> identities = new ArrayList<>();
        if (raw.contains("|")) {
            String[] parts = raw.split("\\|", 2);
            if (parts[0].isBlank() || parts[1].isBlank()) {
                return "目标格式应为 <玩家名> 或 <groupOpenId>|<memberOpenId>";
            }
            identities.add(new String[]{parts[0].trim(), parts[1].trim()});
        } else {
            for (QQBindStore.Binding binding : rt.bindStore.bindingsForPlayer(raw)) {
                identities.add(new String[]{binding.groupOpenId(), binding.memberOpenId()});
            }
            if (identities.isEmpty()) {
                return "没有找到玩家名“" + raw + "”绑定的 QQ 身份；可改用 <groupOpenId>|<memberOpenId>";
            }
        }
        int count = 0;
        StringBuilder who = new StringBuilder();
        for (String[] identity : identities) {
            int n = rt.memory.countForIdentity(identity[0], identity[1]);
            count += n;
            if (!who.isEmpty()) {
                who.append("、");
            }
            who.append(identity[0]).append("|").append(identity[1]);
        }
        if (count == 0) {
            return "这些 QQ 身份没有记忆：" + who;
        }
        if (!confirm) {
            return "将删除 " + count + " 条记忆（" + who + "）；确认请执行 /mcagent memory purge "
                    + raw + " confirm";
        }
        int removed = 0;
        try {
            for (String[] identity : identities) {
                removed += rt.memory.purge(identity[0], identity[1]);
            }
        } catch (RuntimeException e) {
            return "清理记忆失败：" + e.getMessage();
        }
        LOGGER.info("MCAgent memory purge target={} entries={}", raw, removed);
        return "已删除 " + removed + " 条记忆（" + who + "）";
    }

    /** Re-reads memories.json from disk without reconnecting the gateway. */
    public boolean requestMemoryReload() {
        Runtime rt = runtime;
        if (rt == null || rt.memory == null) {
            return false;
        }
        try {
            lifecycleExecutor.execute(() -> {
                if (rt != runtime || stopped) {
                    return;
                }
                boolean ok = rt.memory.reload();
                if (rt.summaries != null) {
                    rt.summaries.reload();
                }
                LOGGER.info("MCAgent memory reloaded by command: {}", ok ? "ok" : "failed (see warnings)");
            });
            return true;
        } catch (RejectedExecutionException e) {
            return false;
        }
    }

    /** Clears persisted/in-memory session history and rolling summaries (keeps long-term memories). */
    public String memoryClearSessionsText() {
        Runtime rt = runtime;
        if (rt == null) {
            return "MCAgent 未运行，无法清空会话记忆";
        }
        if (rt.memory == null) {
            return "记忆已禁用（config 中 agent.memory.enabled=false）";
        }
        rt.conversations.clearSessions();
        if (rt.summaries != null) {
            rt.summaries.clear();
        }
        return "已清空会话记忆（最近对话与摘要）；长期记忆保留";
    }

    public String statusText() {
        Runtime rt = runtime;
        MCAgentConfig shown = rt != null ? rt.config : loadedConfig;
        StringBuilder text = new StringBuilder();
        text.append("active=").append(rt != null && rt.active.get())
                .append(" | status=").append(lifecycleStatus)
                .append(" | gateway=").append(rt == null ? "not started" : (rt.gateway.isConnected() ? "READY" : "connecting"))
                .append(" | queue=").append(rt == null ? 0 : rt.agentExecutor.getQueue().size())
                .append(" | groups=").append(discoveredGroups.size())
                .append(" | allowedGroups=")
                .append(shown == null ? "unknown"
                        : shown.allowedGroupOpenIds.isEmpty() ? "ANY (discovery)" : shown.allowedGroupOpenIds.size());
        if (shown != null) {
            text.append(" | LLM=").append(shown.llm.model).append(" @ ").append(shown.llm.baseUrl)
                    .append(" | appIdConfigured=").append(!shown.appId.isBlank())
                    .append(" | llmKeyConfigured=").append(!shown.llm.apiKey.isBlank())
                    .append(" | agentMaxSteps=").append(shown.agent.maxSteps)
                    .append(" | agentMaxToolCalls=").append(shown.agent.maxToolCalls);
        }
        if (rt != null) {
            if (rt.groupMessages != null) {
                text.append(" | groupMessages=on stored=").append(rt.groupMessages.storedMessages())
                        .append(" groups=").append(rt.groupMessages.storedGroups());
                if (rt.groupActivation != null) {
                    GroupActivationService.Stats gs = rt.groupActivation.stats();
                    text.append(" | activation=").append(rt.groupActivation.activationEnabled() ? "on" : "off")
                            .append(" received=").append(gs.received())
                            .append(" judgeCalls=").append(gs.judgeCalls())
                            .append(" judgeFailures=").append(gs.judgeFailures())
                            .append(" triggered=").append(gs.triggered());
                }
            } else {
                text.append(" | groupMessages=off");
            }
            if (rt.gameMessages != null) {
                text.append(" | gameChat=on stored=").append(rt.gameMessages.storedMessages())
                        .append(" groups=").append(rt.gameMessages.storedGroups());
                if (rt.gameChat != null) {
                    GameChatService.Stats gs = rt.gameChat.stats();
                    text.append(" received=").append(gs.received())
                            .append(" direct=").append(gs.direct())
                            .append(" full=").append(gs.full())
                            .append(" rateLimited=").append(gs.rateLimited())
                            .append(" queueDropped=").append(gs.queueDropped());
                }
                if (rt.gameActivation != null) {
                    GroupActivationService.Stats as = rt.gameActivation.stats();
                    text.append(" | gameActivation=").append(rt.gameActivation.activationEnabled() ? "on" : "off")
                            .append(" triggered=").append(as.triggered())
                            .append(" judgeCalls=").append(as.judgeCalls())
                            .append(" judgeFailures=").append(as.judgeFailures());
                }
            } else {
                text.append(" | gameChat=off");
            }
            if (rt.proactiveLimiter != null) {
                text.append(" | proactive=").append(rt.proactiveLimiter.statusText());
            }
            text.append(" | tools=").append(rt.tools.names())
                    .append(" | knowledge=")
                    .append(rt.knowledge == null ? "disabled" : rt.knowledge.lastReport().summary())
                    .append(" | sessions=").append(rt.conversations.size())
                    .append(" | sessionsPersisted=").append(rt.conversations.persisted())
                    .append(" | memory=").append(rt.memory == null ? "disabled" : rt.memory.summary())
                    .append(" | workspace=").append(rt.workspace == null ? "disabled" : rt.workspace.statusText())
                    .append(" | summaries=").append(rt.summaries == null ? 0 : rt.summaries.size())
                    .append(" | memoryJobs=").append(rt.maintenance == null ? "off" : rt.maintenance.stats())
                    .append(" | authAdmins=").append(rt.authStore.adminCount())
                    .append(" | authPending=").append(rt.authStore.pendingCount())
                    .append(" | bindings=").append(rt.bindStore.count())
                    .append(" | bindPending=").append(rt.bindStore.pendingCount())
                    .append(" | rateLimited=").append(rateLimited.get())
                    .append(" | queueDropped=").append(queueDropped.get());
            if (rt.gateway.lastError() != null && !rt.gateway.lastError().isBlank()) {
                text.append(" | lastError=").append(rt.gateway.lastError());
            }
        }
        text.append(" | reloads=").append(reloads.get());
        if (!discoveredGroups.isEmpty()) {
            text.append(" | groupOpenIds=").append(String.join(",", discoveredGroups));
        }
        return text.toString();
    }

    /** All state that belongs to one loaded config generation. Stopped/replaced on reload. */
    private final class Runtime {
        final MCAgentConfig config;
        final ThreadPoolExecutor agentExecutor;
        final QQGatewayClient gateway;
        final AgentCore agentCore;
        final RateLimiter rateLimiter;
        final ConversationStore conversations;
        final QQAuthStore authStore;
        final QQBindStore bindStore;
        final ToolRegistry tools;
        final KnowledgeBaseStore knowledge;
        final MemoryStore memory;
        final MemorySummaryStore summaries;
        final MemoryMaintenance maintenance;
        final WorkspaceStore workspace;
        final GroupMessageStore groupMessages;
        final GroupActivationService groupActivation;
        final GroupMessageStore gameMessages;
        final GroupActivationService gameActivation;
        final GameChatService gameChat;
        final ProactiveMessageLimiter proactiveLimiter;
        final AtomicBoolean active = new AtomicBoolean(true);

        Runtime(MCAgentConfig config, MCAgentPrompts.Content prompts) {
            this.config = config;
            this.knowledge = config.agent.knowledge.enabled
                    ? new KnowledgeBaseStore(dataDir, config.agent.knowledge) : null;
            if (this.knowledge != null) {
                LOGGER.info("MCAgent knowledge loaded: {}", this.knowledge.lastReport().summary());
            }
            Path memoryDir = dataDir.resolve(MemoryStore.DIR_NAME);
            this.memory = config.agent.memory.enabled ? new MemoryStore(memoryDir, config.agent.memory) : null;
            if (this.memory != null) {
                LOGGER.info("MCAgent memory loaded: {} (group={}, sessionPersist={}, background={})",
                        this.memory.summary(), config.agent.memory.group.enabled,
                        config.agent.memory.session.persist, config.agent.memory.background.enabled);
            }
            this.summaries = this.memory != null
                    ? new MemorySummaryStore(memoryDir,
                            config.agent.memory.background.maxSummaryChars,
                            config.agent.memory.background.summaryTtlSeconds,
                            config.agent.history.maxSessions)
                    : null;
            this.workspace = config.agent.tools.workspace
                    ? new WorkspaceStore(dataDir, dataDir, serverDir, config.agent.workspace) : null;
            if (this.workspace != null) {
                LOGGER.info("MCAgent workspace: {}", this.workspace.statusText());
            }
            this.groupMessages = config.groupMessages.enabled
                    ? new GroupMessageStore(dataDir, config.groupMessages.maxMessages) : null;
            this.gameMessages = config.gameChat.enabled
                    ? new GroupMessageStore(dataDir, config.groupMessages.maxMessages, "game-messages") : null;
            boolean activationActive = this.groupMessages != null && config.groupMessages.activation.enabled;
            boolean gameActivationActive = this.gameMessages != null && config.groupMessages.activation.enabled;
            this.proactiveLimiter = activationActive || gameActivationActive
                    ? new ProactiveMessageLimiter(config.groupMessages.activation.botPerMinute,
                            config.groupMessages.activation.groupPerMinute,
                            config.groupMessages.activation.groupPerDay,
                            dataDir.resolve("proactive-state.json"))
                    : null;
            if (this.groupMessages != null) {
                LOGGER.info("MCAgent group messages: enabled, maxMessages={}, activation={}",
                        config.groupMessages.maxMessages, activationActive);
            }
            if (this.gameMessages != null) {
                LOGGER.info("MCAgent game chat: enabled, maxMessages={}, activation={}, botNames={}",
                        config.groupMessages.maxMessages, gameActivationActive, config.botNames);
            }
            this.rateLimiter = new RateLimiter(
                    config.agent.rateLimit.cooldownSeconds,
                    config.agent.rateLimit.perUserPerMinute,
                    config.agent.rateLimit.perGroupPerMinute);
            Path sessionsFile = this.memory != null && config.agent.memory.session.persist
                    && config.agent.history.enabled ? memoryDir.resolve(ConversationStore.FILE_NAME) : null;
            int sessionTtlSeconds = sessionsFile != null
                    ? config.agent.memory.session.ttlSeconds : config.agent.history.ttlSeconds;
            this.conversations = new ConversationStore(
                    config.agent.history.enabled,
                    config.agent.history.maxMessages,
                    sessionTtlSeconds,
                    config.agent.history.maxSessions,
                    sessionsFile);
            try {
                this.authStore = QQAuthStore.load(dataDir);
            } catch (Exception e) {
                throw new IllegalStateException("cannot load QQ auth store: " + e.getMessage(), e);
            }
            try {
                this.bindStore = QQBindStore.load(dataDir);
            } catch (Exception e) {
                throw new IllegalStateException("cannot load QQ bind store: " + e.getMessage(), e);
            }

            List<AgentTool> toolList = new ArrayList<>();
            if (config.agent.tools.get_server_status) {
                toolList.add(new ServerStatusTool(serverStartedAtMillis));
            }
            if (config.agent.tools.list_players) {
                toolList.add(new ListPlayersTool());
            }
            if (config.agent.tools.request_qq_auth) {
                toolList.add(new RequestQQAuthTool(authStore));
            }
            if (config.agent.tools.request_qq_bind) {
                toolList.add(new RequestQQBindTool(bindStore));
            }
            if (this.knowledge != null) {
                toolList.add(new KnowledgeListTool(this.knowledge));
                toolList.add(new KnowledgeReadTool(this.knowledge));
            }
            if (this.memory != null) {
                toolList.add(new MemorySaveTool(this.memory));
                toolList.add(new MemorySearchTool(this.memory));
                toolList.add(new MemoryForgetTool(this.memory));
            }
            if (this.workspace != null) {
                toolList.add(new WorkspaceListTool(this.workspace));
                toolList.add(new WorkspaceReadTool(this.workspace));
                toolList.add(new WorkspaceWriteTool(this.workspace));
                toolList.add(new WorkspaceEditTool(this.workspace));
                toolList.add(new WorkspaceDeleteTool(this.workspace));
            }
            if (config.agent.tools.execute_game_command) {
                GameCommandCatalog commandCatalog = new GameCommandCatalog(config.agent.gameCommands);
                if (commandCatalog.isEmpty()) {
                    LOGGER.warn("MCAgent execute_game_command is enabled but gameCommands.commands is empty; tool not registered");
                } else {
                    toolList.add(new ExecuteGameCommandTool(commandCatalog, this.knowledge));
                }
            }
            HttpClient qqHttp = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(10))
                    .version(HttpClient.Version.HTTP_1_1)
                    .build();
            TokenManager tokens = new TokenManager(config, qqHttp);
            QQApiClient api = new QQApiClient(config, tokens, qqHttp);
            String gameReplyName = config.botNames.isEmpty() ? "MCAgent" : config.botNames.get(0);
            ReplySender replySender = (groupOpenId, content, messageId, msgSeq) -> {
                if (AgentRequest.GAME_GROUP_ID.equals(groupOpenId)) {
                    broadcastGameMessage(gameReplyName, content);
                } else {
                    api.sendGroupMessage(groupOpenId, content, messageId, msgSeq);
                }
            };
            if (this.proactiveLimiter != null) {
                toolList.add(new ProactiveSendTool(replySender, this.proactiveLimiter,
                        config.llm.maxReplyCodePoints, active::get));
                toolList.add(new ProactiveSendTool(replySender, this.proactiveLimiter,
                        config.llm.maxReplyCodePoints, active::get, true));
            }
            this.tools = new ToolRegistry(toolList);

            this.agentExecutor = new ThreadPoolExecutor(
                    1, 1, 0L, TimeUnit.MILLISECONDS,
                    new ArrayBlockingQueue<>(32),
                    runnable -> {
                        Thread thread = new Thread(runnable, "MCAgent-Worker");
                        thread.setDaemon(true);
                        return thread;
                    },
                    new ThreadPoolExecutor.AbortPolicy());

            // Game-state tools must run on the global region (main) thread; the worker waits with a timeout.
            ToolExecutor toolExecutor = new ToolExecutor(
                    tools, plugin,
                    runnable -> plugin.getServer().getGlobalRegionScheduler().execute(plugin, runnable),
                    Duration.ofSeconds(config.agent.toolTimeoutSeconds));
            AgentModel model = new OpenAiAgentModel(config.llm);
            AttachmentProcessor attachments = new AttachmentProcessor(config.agent.attachments);
            LOGGER.info("MCAgent attachments: enabled={}, imageInput={}, maxPerMessage={}",
                    config.agent.attachments.enabled, config.agent.attachments.imageInput,
                    config.agent.attachments.maxPerMessage);
            this.maintenance = this.memory != null && config.agent.memory.background.enabled
                    ? new MemoryMaintenance(model, this.memory, this.summaries, this.conversations, config.agent)
                    : null;
            AgentLoop loop = new AgentLoop(model, tools, toolExecutor, conversations, config.agent, prompts,
                    this.knowledge, this.memory, this.summaries, this.maintenance, this.workspace);
            this.agentCore = new AgentCore(loop, replySender,
                    config.llm.maxInputCodePoints, config.llm.maxReplyCodePoints,
                    (group, member) -> AgentRequest.GAME_GROUP_ID.equals(group)
                            ? MCAgentServer.gameRoleForMember(this.bindStore, this.authStore, member)
                            : this.authStore.roleFor(group, member),
                    (group, member) -> AgentRequest.GAME_GROUP_ID.equals(group)
                            ? MCAgentServer.gameBindings(this.bindStore, member)
                            : this.bindStore.bindingsFor(group, member),
                    attachments);
            this.agentCore.setPromptDir(dataDir);
            this.groupActivation = this.groupMessages != null
                    ? new GroupActivationService(config.llm, config.groupMessages.activation,
                            this.groupMessages, model, MCAgentServer.this::wasHandledAsAt,
                            message -> MCAgentServer.this.onActivation(this, message),
                            config.botNames, false)
                    : null;
            this.gameActivation = this.gameMessages != null
                    ? new GroupActivationService(config.llm, config.groupMessages.activation,
                            this.gameMessages, model, id -> false,
                            message -> MCAgentServer.this.onGameActivation(this, message),
                            config.botNames, true)
                    : null;
            this.gameChat = this.gameMessages != null && this.gameActivation != null
                    ? new GameChatService(config.botNames, this.rateLimiter,
                            message -> MCAgentServer.this.onGameDirect(this, message),
                            this.gameActivation::offer)
                    : null;
            this.gateway = new QQGatewayClient(config, tokens, api, this::onGatewayMessage,
                    this::onGatewayFullMessage, this::onGatewayGroupEvent);
        }

        void start() {
            gateway.start();
        }

        void stop() {
            if (!active.compareAndSet(true, false)) {
                return;
            }
            agentCore.close();
            if (groupActivation != null) {
                groupActivation.close();
            }
            if (gameChat != null) {
                gameChat.close();
            }
            if (gameActivation != null) {
                gameActivation.close();
            }
            gateway.stop();
            if (maintenance != null) {
                maintenance.close();
            }
            agentExecutor.shutdownNow();
        }

        private void onGatewayMessage(GroupAtMessage message) {
            MCAgentServer.this.onGroupAt(this, message);
        }

        private void onGatewayFullMessage(GroupAtMessage message) {
            MCAgentServer.this.onFullMessage(this, message);
        }

        private void onGatewayGroupEvent(String groupOpenId, String eventType) {
            MCAgentServer.this.onGroupEvent(this, groupOpenId, eventType);
        }
    }
}
