package com.cosmos.qqagent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpServer;

class LlmClientTest {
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
    void sendsOpenAiCompatibleRequestAndParsesReply() throws Exception {
        AtomicReference<String> authorization = new AtomicReference<>();
        AtomicReference<String> requestBody = new AtomicReference<>();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        executor = Executors.newSingleThreadExecutor();
        server.setExecutor(executor);
        server.createContext("/v1/chat/completions", exchange -> {
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));

            JsonObject message = new JsonObject();
            message.addProperty("content", "{\"action\":\"reply\",\"reply\":\"你好，我在。\"}");
            JsonObject choice = new JsonObject();
            choice.add("message", message);
            JsonArray choices = new JsonArray();
            choices.add(choice);
            JsonObject root = new JsonObject();
            root.add("choices", choices);

            byte[] bytes = root.toString().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();

        QQAgentConfig.Llm config = new QQAgentConfig.Llm();
        config.baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
        config.apiKey = "test-key";
        config.model = "test-model";
        LlmClient client = new LlmClient(config);

        LlmDecision decision = client.analyze("小明", "你好吗");

        assertEquals(LlmDecision.REPLY, decision.action());
        assertEquals("你好，我在。", decision.reply());
        assertEquals("Bearer test-key", authorization.get());
        assertTrue(requestBody.get().contains("\"model\":\"test-model\""));
        assertTrue(requestBody.get().contains("小明"));
        assertTrue(requestBody.get().contains("online_count"));
    }

    @Test
    void parsesFencedJsonDecision() throws Exception {
        LlmDecision decision = LlmClient.parseDecision("""
                ```json
                {"action":"online_count"}
                ```
                """);

        assertEquals(LlmDecision.ONLINE_COUNT, decision.action());
        assertEquals("", decision.reply());
    }

    @Test
    void rejectsInvalidDecision() {
        assertThrows(IOException.class, () -> LlmClient.parseDecision("{\"action\":\"wut\"}"));
        assertThrows(IOException.class, () -> LlmClient.parseDecision("not json"));
    }
}
