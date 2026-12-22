package me.stellarletter.mcagent;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** Minimal QQ Bot REST client: gateway URL lookup and Markdown group replies. */
public final class QQApiClient implements ReplySender {
    private final MCAgentConfig config;
    private final TokenManager tokens;
    private final HttpClient http;

    public QQApiClient(MCAgentConfig config, TokenManager tokens, HttpClient http) {
        this.config = config;
        this.tokens = tokens;
        this.http = http;
    }

    public String gatewayUrl() throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(config.apiBase + "/gateway"))
                .timeout(Duration.ofSeconds(15))
                .header("Authorization", "QQBot " + tokens.getToken())
                .GET()
                .build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        JsonObject json = parseAndCheck(response, "gateway");
        String url = GroupAtMessage.str(json, "url", "");
        if (url.isBlank()) {
            throw new QQApiException("gateway response has no url");
        }
        return url;
    }

    @Override
    public void sendGroupMessage(String groupOpenId, String content, String messageId, int msgSeq) throws Exception {
        String encodedGroup = URLEncoder.encode(groupOpenId, StandardCharsets.UTF_8).replace("+", "%20");
        JsonObject markdown = new JsonObject();
        markdown.addProperty("content", content);
        JsonObject body = new JsonObject();
        body.addProperty("msg_type", 2);
        body.add("markdown", markdown);
        if (messageId != null && !messageId.isBlank()) {
            body.addProperty("msg_id", messageId);
            body.addProperty("msg_seq", Math.max(1, msgSeq));
        }
        HttpRequest request = HttpRequest.newBuilder(URI.create(config.apiBase + "/v2/groups/" + encodedGroup + "/messages"))
                .timeout(Duration.ofSeconds(15))
                .header("Authorization", "QQBot " + tokens.getToken())
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        DetailedLog.event("qq-http", "op=sendGroupMessage status=" + response.statusCode()
                + " messageSeq=" + msgSeq
                + " contentLength=" + content.codePointCount(0, content.length())
                + " body=" + DetailedLog.clip(response.body(), 1000));
        parseAndCheck(response, "send group message");
    }

    private static JsonObject parseAndCheck(HttpResponse<String> response, String operation) throws IOException, QQApiException {
        JsonObject json;
        try {
            json = JsonParser.parseString(response.body()).getAsJsonObject();
        } catch (RuntimeException e) {
            throw new QQApiException(operation + " returned non-JSON HTTP " + response.statusCode());
        }
        if (json.has("code") && !json.get("code").isJsonNull() && json.get("code").getAsInt() != 0) {
            int code = json.get("code").getAsInt();
            String message = GroupAtMessage.str(json, "message", "");
            throw new QQApiException(code, operation + " error " + code + ": " + message);
        }
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new QQApiException(operation + " HTTP " + response.statusCode());
        }
        return json;
    }
}
