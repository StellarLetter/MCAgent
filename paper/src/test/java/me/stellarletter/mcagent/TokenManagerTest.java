package me.stellarletter.mcagent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

class TokenManagerTest {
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
    void cachesTokenWithinExpiry() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        startTokenServer(200, "{\"access_token\":\"tok-123\",\"expires_in\":\"7200\"}", calls);
        TokenManager manager = new TokenManager(configFor(server), HttpClient.newHttpClient());

        assertEquals("tok-123", manager.getToken());
        assertEquals("tok-123", manager.getToken());
        assertEquals(1, calls.get());
    }

    @Test
    void tokenEndpointBusinessErrorIsReported() throws Exception {
        startTokenServer(200, "{\"code\":100007,\"message\":\"appid invalid\"}", new AtomicInteger());
        TokenManager manager = new TokenManager(configFor(server), HttpClient.newHttpClient());

        QQApiException error = assertThrows(QQApiException.class, manager::getToken);

        assertEquals(100007, error.code());
        assertTrue(error.getMessage().contains("appid invalid"));
    }

    private void startTokenServer(int status, String responseBody, AtomicInteger calls) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        executor = Executors.newSingleThreadExecutor();
        server.setExecutor(executor);
        server.createContext("/app/getAppAccessToken", exchange -> {
            calls.incrementAndGet();
            exchange.getRequestBody().readAllBytes();
            byte[] bytes = responseBody.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
    }

    private static MCAgentConfig configFor(HttpServer server) {
        MCAgentConfig config = new MCAgentConfig();
        config.appId = "test-app";
        config.appSecret = "test-secret";
        config.tokenBase = "http://127.0.0.1:" + server.getAddress().getPort();
        return config;
    }
}
