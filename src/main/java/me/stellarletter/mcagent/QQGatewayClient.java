package me.stellarletter.mcagent;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

/**
 * Minimal QQ Bot WebSocket gateway client for GROUP_AT_MESSAGE_CREATE and
 * (when the bot may receive all group messages) GROUP_MESSAGE_CREATE. Both
 * events share the GROUP_AND_C2C_EVENT intent.
 *
 * <p>All model work is handed off to the agent executor by the message handler;
 * this class never touches the Minecraft server thread. It reconnects with
 * exponential backoff and identifies with a fresh access token on each reconnect.</p>
 */
public final class QQGatewayClient {
    private static final Logger LOGGER = LoggerFactory.getLogger("MCAgent");
    private static final int GROUP_AND_C2C_INTENT = 1 << 25;

    private final MCAgentConfig config;
    private final TokenManager tokens;
    private final QQApiClient api;
    private final Consumer<GroupAtMessage> messageHandler;
    private final Consumer<GroupAtMessage> fullMessageHandler;
    private final BiConsumer<String, String> groupHandler;
    private final HttpClient http;
    private final ScheduledExecutorService scheduler;
    private final ExecutorService sender;
    private final AtomicReference<WebSocket> socket = new AtomicReference<>();
    private final AtomicBoolean started = new AtomicBoolean(false);
    private final AtomicBoolean stopped = new AtomicBoolean(false);
    private final AtomicBoolean reconnectScheduled = new AtomicBoolean(false);
    private final AtomicInteger reconnectAttempts = new AtomicInteger(0);
    private final AtomicLong lastSeq = new AtomicLong(0);
    private volatile boolean connected;
    private volatile String lastError = "not connected";
    private volatile ScheduledFuture<?> heartbeat;

    public QQGatewayClient(MCAgentConfig config, TokenManager tokens, QQApiClient api,
                           Consumer<GroupAtMessage> messageHandler,
                           BiConsumer<String, String> groupHandler) {
        this(config, tokens, api, messageHandler, message -> { }, groupHandler);
    }

    public QQGatewayClient(MCAgentConfig config, TokenManager tokens, QQApiClient api,
                           Consumer<GroupAtMessage> messageHandler,
                           Consumer<GroupAtMessage> fullMessageHandler,
                           BiConsumer<String, String> groupHandler) {
        this.config = config;
        this.tokens = tokens;
        this.api = api;
        this.messageHandler = messageHandler;
        this.fullMessageHandler = fullMessageHandler == null ? message -> { } : fullMessageHandler;
        this.groupHandler = groupHandler;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .version(HttpClient.Version.HTTP_1_1)
                .build();
        this.scheduler = Executors.newSingleThreadScheduledExecutor(threads("MCAgent-Gateway"));
        this.sender = Executors.newSingleThreadExecutor(threads("MCAgent-Send"));
    }

    public void start() {
        if (!started.compareAndSet(false, true)) {
            return;
        }
        scheduler.execute(this::connect);
    }

    public void stop() {
        if (!stopped.compareAndSet(false, true)) {
            return;
        }
        connected = false;
        cancelHeartbeat();
        WebSocket ws = socket.getAndSet(null);
        if (ws != null) {
            try {
                ws.abort();
            } catch (RuntimeException ignored) {
                // best effort during server shutdown
            }
        }
        scheduler.shutdownNow();
        sender.shutdownNow();
    }

    public boolean isConnected() {
        return connected;
    }

    public String lastError() {
        return lastError;
    }

    private void connect() {
        if (stopped.get() || socket.get() != null) {
            return;
        }
        try {
            String url = api.gatewayUrl();
            URI uri = URI.create(url);
            lastError = "connecting";
            LOGGER.info("MCAgent connecting to QQ gateway host {}", uri.getHost());
            CompletableFuture<WebSocket> future = http.newWebSocketBuilder()
                    .connectTimeout(Duration.ofSeconds(15))
                    .buildAsync(uri, new GatewayListener());
            future.get(25, TimeUnit.SECONDS);
        } catch (Exception e) {
            lastError = describe(e);
            LOGGER.warn("MCAgent gateway connection failed: {}", lastError);
            scheduleReconnect();
        }
    }

    private void scheduleReconnect() {
        if (stopped.get() || !reconnectScheduled.compareAndSet(false, true)) {
            return;
        }
        int attempt = reconnectAttempts.getAndIncrement();
        long delayMs = Math.min(60_000L, 1_000L << Math.min(attempt, 6));
        long jitterMs = ThreadLocalRandom.current().nextLong(0, 500L);
        long waitMs = delayMs + jitterMs;
        LOGGER.info("MCAgent gateway reconnect in {} ms", waitMs);
        try {
            scheduler.schedule(() -> {
                reconnectScheduled.set(false);
                connect();
            }, waitMs, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException ignored) {
            // stopping
        }
    }

    private void handleFrame(WebSocket ws, String text) {
        JsonObject root;
        try {
            root = JsonParser.parseString(text).getAsJsonObject();
        } catch (RuntimeException e) {
            LOGGER.warn("MCAgent gateway sent invalid JSON");
            return;
        }

        if (root.has("s") && !root.get("s").isJsonNull()) {
            try {
                lastSeq.set(root.get("s").getAsLong());
            } catch (RuntimeException ignored) {
                // ignore malformed sequence
            }
        }

        int op = root.has("op") && !root.get("op").isJsonNull() ? root.get("op").getAsInt() : -1;
        switch (op) {
            case 0 -> handleDispatch(root);
            case 7 -> handleDisconnect(ws, "server requested reconnect");
            case 9 -> handleDisconnect(ws, "invalid session");
            case 10 -> handleHello(ws, root);
            case 11 -> {
                // heartbeat ACK
            }
            default -> {
                // op 1 from the server and unknown opcodes are not needed by this MVP.
            }
        }
    }

    private void handleHello(WebSocket ws, JsonObject root) {
        JsonObject d = root.has("d") && root.get("d").isJsonObject() ? root.getAsJsonObject("d") : new JsonObject();
        long intervalMs = 45_000L;
        if (d.has("heartbeat_interval") && !d.get("heartbeat_interval").isJsonNull()) {
            try {
                intervalMs = Math.max(5_000L, d.get("heartbeat_interval").getAsLong());
            } catch (RuntimeException ignored) {
                // keep documented default
            }
        }
        startHeartbeat(intervalMs);
        sendIdentify(ws);
    }

    private void handleDispatch(JsonObject root) {
        String type = GroupAtMessage.str(root, "t", "");
        JsonObject d = root.has("d") && root.get("d").isJsonObject() ? root.getAsJsonObject("d") : null;
        switch (type) {
            case "READY" -> {
                connected = true;
                lastError = "";
                reconnectAttempts.set(0);
                LOGGER.info("MCAgent gateway READY");
                DetailedLog.event("gateway", "READY");
            }
            case "GROUP_AT_MESSAGE_CREATE" -> {
                GroupAtMessage message = GroupAtMessage.from(d);
                if (message != null) {
                    DetailedLog.event("gateway", "dispatch t=" + type + " id=" + message.id());
                    messageHandler.accept(message);
                }
            }
            case "GROUP_MESSAGE_CREATE" -> {
                // QQ now silently pushes group @-mentions as GROUP_MESSAGE_CREATE with
                // mentions[].is_you=true (the old GROUP_AT_MESSAGE_CREATE is still
                // accepted). Route those as direct @ rounds even when the full-group
                // message feature is off; all messages keep the full-message path.
                GroupAtMessage message = GroupAtMessage.from(d);
                if (message != null) {
                    DetailedLog.event("gateway", "dispatch t=" + type + " id=" + message.id()
                            + " mentionsBot=" + message.mentionsBot());
                    if (message.mentionsBot()) {
                        messageHandler.accept(message);
                    }
                    fullMessageHandler.accept(message);
                }
            }
            case "GROUP_ADD_ROBOT", "GROUP_DEL_ROBOT" -> {
                String groupOpenId = d == null ? "" : GroupAtMessage.str(d, "group_openid", "");
                if (!groupOpenId.isBlank()) {
                    DetailedLog.event("gateway", "dispatch t=" + type + " group=" + groupOpenId);
                    groupHandler.accept(groupOpenId, type);
                }
            }
            default -> {
                // C2C and other events are deliberately not handled by this mod.
                DetailedLog.event("gateway", "unhandled t=" + type);
            }
        }
    }

    private void sendIdentify(WebSocket ws) {
        try {
            sender.execute(() -> {
                try {
                    String token = tokens.getToken();
                    JsonObject d = new JsonObject();
                    d.addProperty("token", "QQBot " + token);
                    d.addProperty("intents", GROUP_AND_C2C_INTENT);
                    JsonElement shard = JsonParser.parseString("[0,1]");
                    d.add("shard", shard);
                    JsonObject properties = new JsonObject();
                    properties.addProperty("$os", "linux");
                    properties.addProperty("$browser", "mcagent");
                    properties.addProperty("$device", "mcagent");
                    d.add("properties", properties);
                    JsonObject payload = new JsonObject();
                    payload.addProperty("op", 2);
                    payload.add("d", d);
                    send(ws, payload);
                } catch (Exception e) {
                    handleDisconnect(ws, "identify failed: " + describe(e));
                }
            });
        } catch (RejectedExecutionException ignored) {
            // stopping
        }
    }

    private void startHeartbeat(long intervalMs) {
        cancelHeartbeat();
        try {
            heartbeat = scheduler.scheduleAtFixedRate(this::sendHeartbeat,
                    intervalMs, intervalMs, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException ignored) {
            // stopping
        }
    }

    private void cancelHeartbeat() {
        ScheduledFuture<?> current = heartbeat;
        heartbeat = null;
        if (current != null) {
            current.cancel(false);
        }
    }

    private void sendHeartbeat() {
        if (!connected || stopped.get()) {
            return;
        }
        WebSocket ws = socket.get();
        if (ws == null) {
            return;
        }
        JsonObject payload = new JsonObject();
        payload.addProperty("op", 1);
        long seq = lastSeq.get();
        payload.add("d", seq > 0 ? new JsonPrimitive(seq) : JsonNull.INSTANCE);
        send(ws, payload);
    }

    private void send(WebSocket ws, JsonObject payload) {
        if (stopped.get()) {
            return;
        }
        try {
            sender.execute(() -> {
                if (stopped.get()) {
                    return;
                }
                try {
                    synchronized (ws) {
                        ws.sendText(payload.toString(), true).join();
                    }
                } catch (RuntimeException e) {
                    handleSendFailure(ws, e);
                }
            });
        } catch (RejectedExecutionException ignored) {
            // stopping
        }
    }

    private void handleSendFailure(WebSocket ws, Throwable error) {
        if (ws == socket.get()) {
            handleDisconnect(ws, "send failed: " + describe(error));
        }
    }

    private void handleDisconnect(WebSocket ws, String reason) {
        if (stopped.get() || !socket.compareAndSet(ws, null)) {
            return;
        }
        connected = false;
        lastError = reason;
        cancelHeartbeat();
        try {
            ws.abort();
        } catch (RuntimeException ignored) {
            // close best effort
        }
        LOGGER.warn("MCAgent gateway disconnected: {}", reason);
        scheduleReconnect();
    }

    private static String describe(Throwable error) {
        Throwable cause = error;
        while (cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }
        String text = cause.getClass().getSimpleName() + ": " + cause.getMessage();
        return text.length() <= 240 ? text : text.substring(0, 240) + "...";
    }

    private static ThreadFactory threads(String name) {
        return runnable -> {
            Thread thread = new Thread(runnable, name);
            thread.setDaemon(true);
            return thread;
        };
    }

    private final class GatewayListener implements WebSocket.Listener {
        private final StringBuilder textBuffer = new StringBuilder();

        @Override
        public void onOpen(WebSocket webSocket) {
            if (stopped.get()) {
                webSocket.abort();
                return;
            }
            // Set the reference here (rather than after buildAsync returns) so
            // Hello/close callbacks that arrive immediately still have a live socket.
            socket.set(webSocket);
            webSocket.request(1);
        }

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            textBuffer.append(data);
            if (last) {
                String message = textBuffer.toString();
                textBuffer.setLength(0);
                if (!stopped.get() && webSocket == socket.get()) {
                    try {
                        handleFrame(webSocket, message);
                    } catch (RuntimeException e) {
                        LOGGER.warn("MCAgent gateway frame handling failed: {}", describe(e));
                    }
                }
            }
            webSocket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
            handleDisconnect(webSocket, "closed " + statusCode + (reason == null || reason.isBlank() ? "" : ": " + reason));
            return null;
        }

        @Override
        public void onError(WebSocket webSocket, Throwable error) {
            handleDisconnect(webSocket, "error: " + describe(error));
        }
    }
}
