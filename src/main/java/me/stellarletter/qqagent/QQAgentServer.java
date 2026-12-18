package me.stellarletter.qqagent;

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

import net.minecraft.server.MinecraftServer;

/**
 * Stable controller around one reloadable {@link Runtime}. Net/minecraft work
 * and model work never share a thread: gateway callbacks enqueue, the single
 * agent worker runs the loop, and tools run via server.execute(...).
 */
public final class QQAgentServer {
    private static final Logger LOGGER = LoggerFactory.getLogger("QQAgent");
    private static volatile QQAgentServer INSTANCE;

    private final MinecraftServer server;
    private final Path configDir;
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
    private volatile QQAgentConfig loadedConfig;
    private volatile String lifecycleStatus = "not started";
    private volatile boolean stopped;

    private QQAgentServer(MinecraftServer server, Path configDir) {
        this.server = server;
        this.configDir = configDir;
        this.lifecycleExecutor = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "QQAgent-Lifecycle");
            thread.setDaemon(true);
            return thread;
        });
    }

    public static void bootstrap(MinecraftServer server) {
        if (INSTANCE != null) {
            LOGGER.warn("QQAgent is already initialized; ignoring duplicate server-start event");
            return;
        }
        QQAgentServer instance = new QQAgentServer(server, server.getServerDirectory().resolve("config"));
        INSTANCE = instance;
        instance.submitReload("startup");
    }

    public static QQAgentServer get() {
        return INSTANCE;
    }

    /** Queue a config reload + gateway reconnect without blocking the server thread. */
    public static void requestReload() {
        QQAgentServer instance = INSTANCE;
        if (instance != null) {
            instance.submitReload("command");
        }
    }

    public static void stop() {
        QQAgentServer instance = INSTANCE;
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
            LOGGER.info("QQAgent reload already queued/running; ignoring {}", reason);
            return;
        }
        try {
            lifecycleExecutor.execute(() -> {
                try {
                    reloadNow(reason);
                } catch (Throwable t) {
                    lifecycleStatus = "reload failed: " + t;
                    LOGGER.error("QQAgent reload failed: {}", t.toString());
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
        QQAgentConfig newConfig;
        QQAgentPrompts.Content newPrompts;
        try {
            newConfig = QQAgentConfig.load(configDir);
            newPrompts = QQAgentPrompts.load(configDir);
        } catch (Exception e) {
            // Keep the old runtime: a typo in the config/prompt files should not take the bot offline.
            lifecycleStatus = (runtime == null ? "start failed: " : "reload failed (kept old): ") + e.getMessage();
            LOGGER.error("QQAgent reload config/prompt load failed; keeping old runtime: {}", e.toString());
            DetailedLog.event("lifecycle", "reload failed reason=" + reason + " error=" + e);
            return;
        }
        loadedConfig = newConfig;
        DetailedLog.configure(
                server.getServerDirectory().resolve(newConfig.agent.detailedLogFile),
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
                + " knowledge=" + newConfig.agent.knowledge.enabled
                + " detailedLog=" + newConfig.agent.detailedLog
                + " detailedLogFile=" + newConfig.agent.detailedLogFile);

        if (!newConfig.enabled) {
            stopOldRuntime();
            lifecycleStatus = "disabled (enabled=false)";
            LOGGER.info("QQAgent is disabled in config/{}", QQAgentConfig.FILE_NAME);
            DetailedLog.event("lifecycle", "disabled (enabled=false)");
            return;
        }
        if (newConfig.appId.isBlank() || newConfig.appSecret.isBlank()) {
            stopOldRuntime();
            lifecycleStatus = "missing appId/appSecret";
            LOGGER.error("QQAgent enabled but appId/appSecret are empty; nothing connected");
            DetailedLog.event("lifecycle", "missing appId/appSecret; nothing connected");
            return;
        }

        Runtime next;
        try {
            next = new Runtime(newConfig, newPrompts);
        } catch (Exception e) {
            lifecycleStatus = (runtime == null ? "start failed: " : "reload failed (kept old): ") + e;
            LOGGER.error("QQAgent runtime construction failed; keeping old runtime: {}", e.toString());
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
            LOGGER.error("QQAgent runtime start failed: {}", e.toString());
            return;
        }
        if (stopped) {
            runtime = null;
            next.stop();
            return;
        }
        lifecycleStatus = "running";
        reloads.incrementAndGet();
        LOGGER.info("QQAgent started: LLM model={} @ {}, tools={}, allowed groups={}",
                newConfig.llm.model, newConfig.llm.baseUrl, next.tools.names(),
                newConfig.allowedGroupOpenIds.isEmpty() ? "ANY (discovery mode)" : newConfig.allowedGroupOpenIds.size());
        DetailedLog.event("lifecycle", "started llm=" + newConfig.llm.model + " tools=" + next.tools.names()
                + " allowedGroups=" + (newConfig.allowedGroupOpenIds.isEmpty() ? "ANY" : newConfig.allowedGroupOpenIds.size()));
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
        LOGGER.info("QQAgent stopped");
    }

    private void onGroupAt(Runtime source, GroupAtMessage message) {
        if (source != runtime || !source.active.get()) {
            return;
        }
        boolean allowed = source.config.allowedGroupOpenIds.isEmpty()
                || source.config.allowedGroupOpenIds.contains(message.groupOpenId());
        if (!allowed) {
            if (warnedGroups.add(message.groupOpenId())) {
                LOGGER.info("QQAgent ignores group {}: not in allowedGroupOpenIds", message.groupOpenId());
            }
            DetailedLog.event("drop", "message=" + message.id() + " group=" + message.groupOpenId()
                    + " reason=group not allowed");
            return;
        }
        if (discoveredGroups.add(message.groupOpenId())) {
            LOGGER.info("QQAgent discovered group_openid={} (add it to allowedGroupOpenIds after verification)",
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
            LOGGER.warn("QQAgent worker queue is full; dropping message {}", message.id());
            DetailedLog.event("drop", "message=" + message.id() + " reason=worker queue full");
        }
    }

    private void onGroupEvent(Runtime source, String groupOpenId, String eventType) {
        if (source != runtime) {
            return;
        }
        if (discoveredGroups.add(groupOpenId)) {
            LOGGER.info("QQAgent discovered group_openid={} via {}", groupOpenId, eventType);
        } else {
            LOGGER.info("QQAgent received {} for group {}", eventType, groupOpenId);
        }
    }

    public record AuthApprovalResult(boolean ok, String message) {
    }

    public record BindResult(boolean ok, String message) {
    }

    /** Called by the console-only /qqagent auth command. */
    public AuthApprovalResult approveAuth(String receipt, QQAuthRole role) {
        Runtime rt = runtime;
        if (rt == null) {
            return new AuthApprovalResult(false, "QQAgent 未运行，无法完成认证");
        }
        try {
            QQAuthStore.Approval approval = rt.authStore.approve(receipt, role);
            LOGGER.info("QQAgent authenticated QQ member {} in group {} as {}",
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

    /** Called by the in-game /qqagent bind command on behalf of the executing player. */
    public BindResult bindQQ(String receipt, UUID playerUuid, String playerName) {
        Runtime rt = runtime;
        if (rt == null) {
            return new BindResult(false, "QQAgent 未运行，无法完成绑定");
        }
        try {
            QQBindStore.Approval approval = rt.bindStore.bind(receipt, playerUuid, playerName);
            LOGGER.info("QQAgent bound Minecraft player {} ({}) to QQ member {} in group {}",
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

    /** Summary for {@code /qqagent kb}. */
    public String knowledgeStatusText(boolean detail) {
        Runtime rt = runtime;
        if (rt == null) {
            return "QQAgent 未运行，无法查看知识库";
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
                .append(" | dir=config/qqagent/").append(KnowledgeBaseStore.DIR_NAME);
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
                LOGGER.info("QQAgent knowledge reloaded by command: {}", report.summary());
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
            return new KnowledgeBaseStore.CreateResult(false, "QQAgent 未运行，无法创建知识库");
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

    public String statusText() {
        Runtime rt = runtime;
        QQAgentConfig shown = rt != null ? rt.config : loadedConfig;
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
            text.append(" | tools=").append(rt.tools.names())
                    .append(" | knowledge=")
                    .append(rt.knowledge == null ? "disabled" : rt.knowledge.lastReport().summary())
                    .append(" | sessions=").append(rt.conversations.size())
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
        final QQAgentConfig config;
        final ThreadPoolExecutor agentExecutor;
        final QQGatewayClient gateway;
        final AgentCore agentCore;
        final RateLimiter rateLimiter;
        final ConversationStore conversations;
        final QQAuthStore authStore;
        final QQBindStore bindStore;
        final ToolRegistry tools;
        final KnowledgeBaseStore knowledge;
        final AtomicBoolean active = new AtomicBoolean(true);

        Runtime(QQAgentConfig config, QQAgentPrompts.Content prompts) {
            this.config = config;
            this.knowledge = config.agent.knowledge.enabled
                    ? new KnowledgeBaseStore(configDir, config.agent.knowledge) : null;
            if (this.knowledge != null) {
                LOGGER.info("QQAgent knowledge loaded: {}", this.knowledge.lastReport().summary());
            }
            this.rateLimiter = new RateLimiter(
                    config.agent.rateLimit.cooldownSeconds,
                    config.agent.rateLimit.perUserPerMinute,
                    config.agent.rateLimit.perGroupPerMinute);
            this.conversations = new ConversationStore(
                    config.agent.history.enabled,
                    config.agent.history.maxMessages,
                    config.agent.history.ttlSeconds,
                    config.agent.history.maxSessions);
            try {
                this.authStore = QQAuthStore.load(configDir);
            } catch (Exception e) {
                throw new IllegalStateException("cannot load QQ auth store: " + e.getMessage(), e);
            }
            try {
                this.bindStore = QQBindStore.load(configDir);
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
            if (config.agent.tools.execute_game_command) {
                GameCommandCatalog commandCatalog = new GameCommandCatalog(config.agent.gameCommands);
                if (commandCatalog.isEmpty()) {
                    LOGGER.warn("QQAgent execute_game_command is enabled but gameCommands.commands is empty; tool not registered");
                } else {
                    toolList.add(new ExecuteGameCommandTool(commandCatalog, this.knowledge));
                }
            }
            this.tools = new ToolRegistry(toolList);

            HttpClient qqHttp = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(10))
                    .version(HttpClient.Version.HTTP_1_1)
                    .build();
            TokenManager tokens = new TokenManager(config, qqHttp);
            QQApiClient api = new QQApiClient(config, tokens, qqHttp);

            this.agentExecutor = new ThreadPoolExecutor(
                    1, 1, 0L, TimeUnit.MILLISECONDS,
                    new ArrayBlockingQueue<>(32),
                    runnable -> {
                        Thread thread = new Thread(runnable, "QQAgent-Worker");
                        thread.setDaemon(true);
                        return thread;
                    },
                    new ThreadPoolExecutor.AbortPolicy());

            ToolExecutor toolExecutor = new ToolExecutor(
                    tools, server, server::execute, Duration.ofSeconds(config.agent.toolTimeoutSeconds));
            AgentModel model = new OpenAiAgentModel(config.llm);
            AgentLoop loop = new AgentLoop(model, tools, toolExecutor, conversations, config.agent, prompts,
                    this.knowledge);
            this.agentCore = new AgentCore(loop, api::sendGroupMessage,
                    config.llm.maxInputCodePoints, config.llm.maxReplyCodePoints,
                    authStore::roleFor, bindStore::bindingsFor);
            this.gateway = new QQGatewayClient(config, tokens, api, this::onGatewayMessage, this::onGatewayGroupEvent);
        }

        void start() {
            gateway.start();
        }

        void stop() {
            if (!active.compareAndSet(true, false)) {
                return;
            }
            agentCore.close();
            gateway.stop();
            agentExecutor.shutdownNow();
        }

        private void onGatewayMessage(GroupAtMessage message) {
            QQAgentServer.this.onGroupAt(this, message);
        }

        private void onGatewayGroupEvent(String groupOpenId, String eventType) {
            QQAgentServer.this.onGroupEvent(this, groupOpenId, eventType);
        }
    }
}
