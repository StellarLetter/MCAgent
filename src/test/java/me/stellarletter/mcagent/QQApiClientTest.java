package me.stellarletter.mcagent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;

class QQApiClientTest {
    private HttpServer server;
    private ExecutorService executor;

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
        if (executor != null) {
            executor.shutdownNow();
        }
    }

    @Test
    void readsGatewayUrlAndSendsPassiveGroupReply() throws Exception {
        AtomicReference<String> gatewayAuth = new AtomicReference<>();
        AtomicReference<String> messageAuth = new AtomicReference<>();
        AtomicReference<String> messageRawPath = new AtomicReference<>();
        AtomicReference<String> messageBody = new AtomicReference<>();

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        executor = Executors.newSingleThreadExecutor();
        server.setExecutor(executor);
        server.createContext("/app/getAppAccessToken", exchange -> {
            exchange.getRequestBody().readAllBytes();
            send(exchange, "{\"access_token\":\"tok-123\",\"expires_in\":7200}");
        });
        server.createContext("/gateway", exchange -> {
            gatewayAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            send(exchange, "{\"url\":\"wss://example.invalid/websocket\"}");
        });
        server.createContext("/v2/groups/", exchange -> {
            messageAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            messageRawPath.set(exchange.getRequestURI().getRawPath());
            messageBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            send(exchange, "{\"id\":\"sent-1\"}");
        });
        server.start();

        MCAgentConfig config = new MCAgentConfig();
        config.appId = "test-app";
        config.appSecret = "test-secret";
        config.tokenBase = "http://127.0.0.1:" + server.getAddress().getPort();
        config.apiBase = "http://127.0.0.1:" + server.getAddress().getPort();
        HttpClient http = HttpClient.newHttpClient();
        TokenManager tokens = new TokenManager(config, http);
        QQApiClient api = new QQApiClient(config, tokens, http);

        assertEquals("wss://example.invalid/websocket", api.gatewayUrl());
        assertEquals("QQBot tok-123", gatewayAuth.get());

        api.sendGroupMessage("group openid", "你好", "message-1", 1);

        assertEquals("QQBot tok-123", messageAuth.get());
        assertEquals("/v2/groups/group%20openid/messages", messageRawPath.get());
        JsonObject body = JsonParser.parseString(messageBody.get()).getAsJsonObject();
        assertEquals(2, body.get("msg_type").getAsInt());
        assertEquals("你好", body.getAsJsonObject("markdown").get("content").getAsString());
        assertFalse(body.has("content"));
        assertEquals("message-1", body.get("msg_id").getAsString());
        assertEquals(1, body.get("msg_seq").getAsInt());
        assertTrue(messageBody.get().contains("\"msg_type\":2"));
    }

    @Test
    void sendProactiveGroupMessageOmitsMessageId() throws Exception {
        AtomicReference<String> messageBody = new AtomicReference<>();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        executor = Executors.newSingleThreadExecutor();
        server.setExecutor(executor);
        server.createContext("/app/getAppAccessToken", exchange -> {
            exchange.getRequestBody().readAllBytes();
            send(exchange, "{\"access_token\":\"tok-123\",\"expires_in\":7200}");
        });
        server.createContext("/v2/groups/", exchange -> {
            messageBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            send(exchange, "{\"id\":\"sent-1\"}");
        });
        server.start();

        MCAgentConfig config = new MCAgentConfig();
        config.appId = "test-app";
        config.appSecret = "test-secret";
        config.tokenBase = "http://127.0.0.1:" + server.getAddress().getPort();
        config.apiBase = "http://127.0.0.1:" + server.getAddress().getPort();
        HttpClient http = HttpClient.newHttpClient();
        QQApiClient api = new QQApiClient(config, new TokenManager(config, http), http);

        api.sendGroupMessage("group-1", "主动消息", null, 0);

        JsonObject body = JsonParser.parseString(messageBody.get()).getAsJsonObject();
        assertEquals(2, body.get("msg_type").getAsInt());
        assertEquals("主动消息", body.getAsJsonObject("markdown").get("content").getAsString());
        assertFalse(body.has("content"));
        assertFalse(body.has("msg_id"));
        assertFalse(body.has("msg_seq"));
    }

    private static void send(com.sun.net.httpserver.HttpExchange exchange, String body) throws java.io.IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
