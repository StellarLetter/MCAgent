package com.cosmos.qqagent;

import java.net.http.HttpClient;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.minecraft.server.MinecraftServer;

/**
 * Owns the QQ gateway, the LLM client, and the single dedicated agent worker.
 * Nothing here runs model or QQ network I/O on the Minecraft server thread.
 */
public final class QQAgentServer {
    private static final Logger LOGGER = LoggerFactory.getLogger("QQAgent");
    private static volatile QQAgentServer INSTANCE;

    private final MinecraftServer server;
    private final QQAgentConfig config;
    private final Set<String> discoveredGroups = ConcurrentHashMap.newKeySet();
    private final Set<String> warnedGroups = ConcurrentHashMap.newKeySet();
    private final ConcurrentHashMap<String, Long> seenMessages = new ConcurrentHashMap<>();

    private volatile boolean active;
    private volatile String statusDetail = "not started";
    private ThreadPoolExecutor agentExecutor;
    private QQGatewayClient gateway;
    private AgentCore agentCore;

    private QQAgentServer(MinecraftServer server, QQAgentConfig config) {
        this.server = server;
        this.config = config;
    }

    public static void bootstrap(MinecraftServer server) {
        if (INSTANCE != null) {
            LOGGER.warn("QQAgent is already initialized; ignoring duplicate server-start event");
            return;
        }
        Path configDir = server.getServerDirectory().resolve("config");
        QQAgentConfig config;
        String loadError = null;
        try {
            config = QQAgentConfig.load(configDir);
        } catch (Exception e) {
            LOGGER.error("QQAgent config load failed; using disabled defaults: {}", e.toString());
            config = QQAgentConfig.defaults();
            loadError = "config load failed: " + e.getMessage();
        }
        QQAgentServer instance = new QQAgentServer(server, config);
        INSTANCE = instance;
        if (loadError != null) {
            instance.statusDetail = loadError;
            return;
        }
        if (!config.enabled) {
            instance.statusDetail = "disabled (enabled=false)";
            LOGGER.info("QQAgent is disabled in config/{}", QQAgentConfig.FILE_NAME);
            return;
        }
        if (config.appId.isBlank() || config.appSecret.isBlank()) {
            instance.statusDetail = "missing appId/appSecret";
            LOGGER.error("QQAgent enabled but appId/appSecret are empty; nothing connected");
            return;
        }
        instance.start();
    }

    private void start() {
        try {
            HttpClient qqHttp = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(10))
                    .version(HttpClient.Version.HTTP_1_1)
                    .build();
            TokenManager tokens = new TokenManager(config, qqHttp);
            QQApiClient api = new QQApiClient(config, tokens, qqHttp);

            agentExecutor = new ThreadPoolExecutor(
                    1, 1, 0L, TimeUnit.MILLISECONDS,
                    new ArrayBlockingQueue<>(32),
                    runnable -> {
                        Thread thread = new Thread(runnable, "QQAgent-Worker");
                        thread.setDaemon(true);
                        return thread;
                    },
                    new ThreadPoolExecutor.AbortPolicy());

            agentCore = new AgentCore(
                    new LlmClient(config.llm),
                    this::onlineCount,
                    api::sendGroupMessage,
                    config.llm.maxInputCodePoints,
                    config.llm.maxReplyCodePoints);

            gateway = new QQGatewayClient(config, tokens, api, this::onGroupAt, this::onGroupEvent);
            active = true;
            statusDetail = "connecting";
            gateway.start();
            LOGGER.info("QQAgent started: LLM model={} @ {}, allowed groups={}",
                    config.llm.model, config.llm.baseUrl,
                    config.allowedGroupOpenIds.isEmpty() ? "ANY (discovery mode)" : config.allowedGroupOpenIds.size());
        } catch (Exception e) {
            statusDetail = "start failed: " + e;
            LOGGER.error("QQAgent start failed: {}", e.toString());
            shutdown();
        }
    }

    public static QQAgentServer get() {
        return INSTANCE;
    }

    public static void stop() {
        QQAgentServer instance = INSTANCE;
        INSTANCE = null;
        if (instance != null) {
            instance.shutdown();
        }
    }

    private void shutdown() {
        active = false;
        QQGatewayClient currentGateway = gateway;
        gateway = null;
        if (currentGateway != null) {
            currentGateway.stop();
        }
        ThreadPoolExecutor currentExecutor = agentExecutor;
        agentExecutor = null;
        if (currentExecutor != null) {
            currentExecutor.shutdownNow();
        }
        LOGGER.info("QQAgent stopped");
    }

    /**
     * Reads the player count on the server thread and hands the int back to the
     * waiting agent worker. The server thread only does the O(1) list lookup.
     */
    private int onlineCount() throws Exception {
        CompletableFuture<Integer> result = new CompletableFuture<>();
        try {
            server.execute(() -> {
                try {
                    result.complete(server.getPlayerList().getPlayers().size());
                } catch (Throwable t) {
                    result.completeExceptionally(t);
                }
            });
        } catch (Throwable t) {
            throw new Exception("Minecraft server is not accepting tasks", t);
        }
        return result.get(3, TimeUnit.SECONDS);
    }

    private void onGroupAt(GroupAtMessage message) {
        if (!active || agentCore == null) {
            return;
        }
        boolean allowed = config.allowedGroupOpenIds.isEmpty()
                || config.allowedGroupOpenIds.contains(message.groupOpenId());
        if (!allowed) {
            if (warnedGroups.add(message.groupOpenId())) {
                LOGGER.info("QQAgent ignores group {}: not in allowedGroupOpenIds", message.groupOpenId());
            }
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
            return; // the same group message can be pushed more than once
        }

        try {
            agentExecutor.execute(() -> agentCore.handle(message));
        } catch (RejectedExecutionException e) {
            LOGGER.warn("QQAgent worker queue is full; dropping message {}", message.id());
        }
    }

    private void onGroupEvent(String groupOpenId, String eventType) {
        if (discoveredGroups.add(groupOpenId)) {
            LOGGER.info("QQAgent discovered group_openid={} via {}", groupOpenId, eventType);
        } else {
            LOGGER.info("QQAgent received {} for group {}", eventType, groupOpenId);
        }
    }

    public String statusText() {
        QQGatewayClient g = gateway;
        ThreadPoolExecutor pool = agentExecutor;
        StringBuilder text = new StringBuilder();
        text.append("active=").append(active)
                .append(" | detail=").append(statusDetail)
                .append(" | gateway=").append(g == null ? "not started" : (g.isConnected() ? "READY" : "connecting"))
                .append(" | queue=").append(pool == null ? 0 : pool.getQueue().size())
                .append(" | groups=").append(discoveredGroups.size())
                .append(" | allowedGroups=")
                .append(config.allowedGroupOpenIds.isEmpty() ? "ANY (discovery)" : config.allowedGroupOpenIds.size())
                .append(" | LLM=").append(config.llm.model).append(" @ ").append(config.llm.baseUrl)
                .append(" | appIdConfigured=").append(!config.appId.isBlank())
                .append(" | llmKeyConfigured=").append(!config.llm.apiKey.isBlank());
        if (g != null && g.lastError() != null && !g.lastError().isBlank()) {
            text.append(" | lastError=").append(g.lastError());
        }
        if (!discoveredGroups.isEmpty()) {
            text.append(" | groupOpenIds=").append(String.join(",", discoveredGroups));
        }
        return text.toString();
    }
}
