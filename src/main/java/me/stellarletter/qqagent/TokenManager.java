package me.stellarletter.qqagent;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** Caches the QQ access_token and refreshes it shortly before expiry. */
public final class TokenManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("QQAgent");

    private final QQAgentConfig config;
    private final HttpClient http;
    private String token;
    private volatile long expiresAtNanos;

    public TokenManager(QQAgentConfig config, HttpClient http) {
        this.config = config;
        this.http = http;
    }

    public synchronized String getToken() throws IOException, InterruptedException, QQApiException {
        long now = System.nanoTime();
        if (token != null && now < expiresAtNanos) {
            return token;
        }

        JsonObject body = new JsonObject();
        body.addProperty("appId", config.appId);
        body.addProperty("clientSecret", config.appSecret);
        HttpRequest request = HttpRequest.newBuilder(URI.create(config.tokenBase + "/app/getAppAccessToken"))
                .timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));

        JsonObject json;
        try {
            json = JsonParser.parseString(response.body()).getAsJsonObject();
        } catch (RuntimeException e) {
            throw new QQApiException("token endpoint returned non-JSON HTTP " + response.statusCode());
        }
        // Token errors are returned as HTTP 200 with a non-zero "code".
        if (json.has("code") && !json.get("code").isJsonNull() && json.get("code").getAsInt() != 0) {
            int code = json.get("code").getAsInt();
            String message = GroupAtMessage.str(json, "message", "");
            throw new QQApiException(code, "token error " + code + ": " + message);
        }
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new QQApiException("token HTTP " + response.statusCode());
        }
        String newToken = GroupAtMessage.str(json, "access_token", "");
        if (newToken.isBlank()) {
            throw new QQApiException("token response has no access_token");
        }

        long expiresIn = parseExpiresIn(json.get("expires_in"));
        if (expiresIn <= 0) {
            expiresIn = 7200;
        }
        long refreshLeadSeconds = Math.min(60, Math.max(0, expiresIn / 10));
        token = newToken;
        expiresAtNanos = System.nanoTime() + (expiresIn - refreshLeadSeconds) * 1_000_000_000L;
        LOGGER.info("QQAgent access_token acquired (expires in {}s)", expiresIn);
        return token;
    }

    private static long parseExpiresIn(JsonElement element) {
        if (element == null || element.isJsonNull()) {
            return 7200;
        }
        try {
            if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isNumber()) {
                return element.getAsLong();
            }
            return Long.parseLong(element.getAsString().trim());
        } catch (RuntimeException e) {
            return 7200;
        }
    }

}
