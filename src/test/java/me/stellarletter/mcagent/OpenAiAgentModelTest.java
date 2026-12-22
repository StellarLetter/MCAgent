package me.stellarletter.mcagent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;

class OpenAiAgentModelTest {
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
    void parsesNativeToolCallAndSendsToolDefinitions() throws Exception {
        AtomicReference<String> requestBody = new AtomicReference<>();
        AtomicReference<String> authorization = new AtomicReference<>();
        server = startServer(requestBody, authorization,
                "{\"role\":\"assistant\",\"content\":\"\",\"reasoning_content\":\"keep-me\","
                        + "\"tool_calls\":[{\"id\":\"call-1\",\"type\":\"function\","
                        + "\"function\":{\"name\":\"get_server_status\",\"arguments\":\"{}\"}}]}",
                "tool_calls");

        MCAgentConfig.Llm llm = llm(server);
        OpenAiAgentModel model = new OpenAiAgentModel(llm);
        List<JsonObject> messages = List.of(
                message("system", "you are a test"),
                message("user", "在线几个人？"));
        ToolSpec tool = new ToolSpec("get_server_status", "status", new JsonObject(), true);

        ModelTurn turn = model.complete(messages, List.of(tool), Duration.ofSeconds(5));

        assertTrue(turn.hasToolCalls());
        assertEquals(1, turn.toolCalls().size());
        assertEquals("call-1", turn.toolCalls().get(0).id());
        assertEquals("get_server_status", turn.toolCalls().get(0).name());
        assertEquals("{}", turn.toolCalls().get(0).argumentsJson());
        assertEquals("keep-me", turn.assistantMessage().get("reasoning_content").getAsString());
        assertEquals("Bearer test-key", authorization.get());

        JsonObject sent = JsonParser.parseString(requestBody.get()).getAsJsonObject();
        assertEquals("test-model", sent.get("model").getAsString());
        assertEquals("auto", sent.get("tool_choice").getAsString());
        assertEquals("get_server_status",
                sent.getAsJsonArray("tools").get(0).getAsJsonObject()
                        .getAsJsonObject("function").get("name").getAsString());
    }

    @Test
    void finalTextWithoutToolsIsReturned() throws Exception {
        server = startServer(new AtomicReference<>(), new AtomicReference<>(),
                "{\"role\":\"assistant\",\"content\":\"当前在线 3 人。\"}", "stop");
        OpenAiAgentModel model = new OpenAiAgentModel(llm(server));

        ModelTurn turn = model.complete(List.of(message("user", "在线人数")), List.of(), Duration.ofSeconds(5));

        assertFalse(turn.hasToolCalls());
        assertEquals("当前在线 3 人。", turn.content());
    }

    @Test
    void rejectedRequestWithoutKeyExplainsHowToConfigureIt() throws Exception {
        AtomicReference<String> authorization = new AtomicReference<>("unset");
        server = startErrorServer(401, "{\"error\":{\"message\":\"Authentication Fails\"}}", authorization);
        MCAgentConfig.Llm llm = llm(server);
        llm.apiKey = "";
        OpenAiAgentModel model = new OpenAiAgentModel(llm);

        LlmAuthException error = assertThrows(LlmAuthException.class,
                () -> model.complete(List.of(message("user", "x")), List.of(), Duration.ofSeconds(5)));

        assertTrue(error.getMessage().contains("未配置 API key"));
        assertTrue(error.getMessage().contains("llm.apiKey"));
        assertTrue(error.getMessage().contains("MCAGENT_LLM_API_KEY"));
        assertNull(authorization.get());
    }

    @Test
    void rejectedApiKeyIsReportedClearly() throws Exception {
        AtomicReference<String> authorization = new AtomicReference<>();
        server = startErrorServer(401, "{\"error\":{\"message\":\"Authentication Fails\"}}", authorization);
        MCAgentConfig.Llm llm = llm(server);
        llm.apiKey = "wrong-key";
        OpenAiAgentModel model = new OpenAiAgentModel(llm);

        LlmAuthException error = assertThrows(LlmAuthException.class,
                () -> model.complete(List.of(message("user", "x")), List.of(), Duration.ofSeconds(5)));

        assertTrue(error.getMessage().contains("API key 无效"));
        assertTrue(error.getMessage().contains("llm.apiKey"));
        assertEquals("Bearer wrong-key", authorization.get());
    }

    @Test
    void forbiddenRequestIsReportedAsAccessDenied() throws Exception {
        server = startErrorServer(403, "{\"error\":{\"message\":\"Forbidden\"}}", new AtomicReference<>());
        OpenAiAgentModel model = new OpenAiAgentModel(llm(server));

        LlmAuthException error = assertThrows(LlmAuthException.class,
                () -> model.complete(List.of(message("user", "x")), List.of(), Duration.ofSeconds(5)));

        assertTrue(error.getMessage().contains("HTTP 403"));
        assertTrue(error.getMessage().contains("无权访问"));
    }

    @Test
    void insufficientBalanceIsReportedClearly() throws Exception {
        server = startErrorServer(402, "{\"error\":{\"message\":\"Insufficient Balance\"}}", new AtomicReference<>());
        OpenAiAgentModel model = new OpenAiAgentModel(llm(server));

        LlmAuthException error = assertThrows(LlmAuthException.class,
                () -> model.complete(List.of(message("user", "x")), List.of(), Duration.ofSeconds(5)));

        assertTrue(error.getMessage().contains("HTTP 402"));
        assertTrue(error.getMessage().contains("余额不足"));
    }

    @Test
    void otherHttpErrorsKeepTheGenericMessage() throws Exception {
        server = startErrorServer(500, "{\"error\":{\"message\":\"Internal Error\"}}", new AtomicReference<>());
        OpenAiAgentModel model = new OpenAiAgentModel(llm(server));

        IOException error = assertThrows(IOException.class,
                () -> model.complete(List.of(message("user", "x")), List.of(), Duration.ofSeconds(5)));

        assertFalse(error instanceof LlmAuthException);
        assertTrue(error.getMessage().startsWith("LLM HTTP 500"));
    }

    @Test
    void sendsConfiguredMaxTokensAndThinkingDisabledFlag() throws Exception {
        AtomicReference<String> requestBody = new AtomicReference<>();
        server = startServer(requestBody, new AtomicReference<>(),
                "{\"role\":\"assistant\",\"content\":\"好的。\"}", "stop");
        MCAgentConfig.Llm llm = llm(server);
        llm.maxOutputTokens = 4096;
        llm.disableThinking = true;
        OpenAiAgentModel model = new OpenAiAgentModel(llm);

        model.complete(List.of(message("user", "x")), List.of(), Duration.ofSeconds(5));

        JsonObject sent = JsonParser.parseString(requestBody.get()).getAsJsonObject();
        assertEquals(4096, sent.get("max_tokens").getAsInt());
        assertEquals("disabled", sent.getAsJsonObject("thinking").get("type").getAsString());
    }

    @Test
    void sendsReasoningEffortWhenThinkingIsNotDisabled() throws Exception {
        AtomicReference<String> requestBody = new AtomicReference<>();
        server = startServer(requestBody, new AtomicReference<>(),
                "{\"role\":\"assistant\",\"content\":\"好的。\"}", "stop");
        MCAgentConfig.Llm llm = llm(server);
        llm.reasoningEffort = "high";
        OpenAiAgentModel model = new OpenAiAgentModel(llm);

        model.complete(List.of(message("user", "x")), List.of(), Duration.ofSeconds(5));

        JsonObject sent = JsonParser.parseString(requestBody.get()).getAsJsonObject();
        assertEquals("high", sent.get("reasoning_effort").getAsString());
        assertFalse(sent.has("thinking"));
    }

    @Test
    void disableThinkingWinsOverReasoningEffort() throws Exception {
        AtomicReference<String> requestBody = new AtomicReference<>();
        server = startServer(requestBody, new AtomicReference<>(),
                "{\"role\":\"assistant\",\"content\":\"好的。\"}", "stop");
        MCAgentConfig.Llm llm = llm(server);
        llm.disableThinking = true;
        llm.reasoningEffort = "max";
        OpenAiAgentModel model = new OpenAiAgentModel(llm);

        model.complete(List.of(message("user", "x")), List.of(), Duration.ofSeconds(5));

        JsonObject sent = JsonParser.parseString(requestBody.get()).getAsJsonObject();
        assertEquals("disabled", sent.getAsJsonObject("thinking").get("type").getAsString());
        assertFalse(sent.has("reasoning_effort"));
    }

    @Test
    void outputCutBeforeAnyContentIsReportedAsTruncation() throws Exception {
        server = startServer(new AtomicReference<>(), new AtomicReference<>(),
                "{\"role\":\"assistant\",\"content\":\"\"}", "length");
        OpenAiAgentModel model = new OpenAiAgentModel(llm(server));

        IOException error = assertThrows(IOException.class,
                () -> model.complete(List.of(message("user", "x")), List.of(), Duration.ofSeconds(5)));

        assertTrue(error.getMessage().contains("maxOutputTokens"));
    }

    @Test
    void outputCutMidReplyIsMarkedWithEllipsis() throws Exception {
        server = startServer(new AtomicReference<>(), new AtomicReference<>(),
                "{\"role\":\"assistant\",\"content\":\"被截断的回答\"}", "length");
        OpenAiAgentModel model = new OpenAiAgentModel(llm(server));

        ModelTurn turn = model.complete(List.of(message("user", "x")), List.of(), Duration.ofSeconds(5));

        assertEquals("被截断的回答…", turn.content());
    }

    @Test
    void malformedToolCallIsRejected() throws Exception {
        server = startServer(new AtomicReference<>(), new AtomicReference<>(),
                "{\"role\":\"assistant\",\"content\":\"\","
                        + "\"tool_calls\":[{\"function\":{\"name\":\"get_server_status\",\"arguments\":\"{}\"}}]}",
                "tool_calls");
        OpenAiAgentModel model = new OpenAiAgentModel(llm(server));

        assertThrows(IOException.class,
                () -> model.complete(List.of(message("user", "x")), List.of(), Duration.ofSeconds(5)));
    }

    @Test
    void multimodalContentPartsAreForwardedUnchanged() throws Exception {
        AtomicReference<String> requestBody = new AtomicReference<>();
        server = startServer(requestBody, new AtomicReference<>(),
                "{\"role\":\"assistant\",\"content\":\"看到了\"}", "stop");
        OpenAiAgentModel model = new OpenAiAgentModel(llm(server));

        JsonArray parts = new JsonArray();
        JsonObject text = new JsonObject();
        text.addProperty("type", "text");
        text.addProperty("text", "看看 [附件1]");
        JsonObject image = new JsonObject();
        image.addProperty("type", "image_url");
        JsonObject imageUrl = new JsonObject();
        imageUrl.addProperty("url", "data:image/jpeg;base64,AAAA");
        image.add("image_url", imageUrl);
        parts.add(text);
        parts.add(image);
        JsonObject user = new JsonObject();
        user.addProperty("role", "user");
        user.add("content", parts);

        ModelTurn turn = model.complete(List.of(user), List.of(), Duration.ofSeconds(5));

        assertEquals("看到了", turn.content());
        JsonObject sent = JsonParser.parseString(requestBody.get()).getAsJsonObject();
        JsonArray sentParts = sent.getAsJsonArray("messages").get(0).getAsJsonObject()
                .getAsJsonArray("content");
        assertEquals("text", sentParts.get(0).getAsJsonObject().get("type").getAsString());
        assertEquals("data:image/jpeg;base64,AAAA", sentParts.get(1).getAsJsonObject()
                .getAsJsonObject("image_url").get("url").getAsString());
    }

    private HttpServer startErrorServer(int status, String body, AtomicReference<String> authorization)
            throws Exception {
        HttpServer http = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        executor = Executors.newSingleThreadExecutor();
        http.setExecutor(executor);
        http.createContext("/v1/chat/completions", exchange -> {
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            exchange.getRequestBody().readAllBytes();

            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        http.start();
        return http;
    }

    private HttpServer startServer(AtomicReference<String> requestBody,
                                   AtomicReference<String> authorization,
                                   String assistantMessage, String finishReason) throws Exception {
        HttpServer http = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        executor = Executors.newSingleThreadExecutor();
        http.setExecutor(executor);
        http.createContext("/v1/chat/completions", exchange -> {
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));

            JsonObject choice = new JsonObject();
            choice.add("message", JsonParser.parseString(assistantMessage));
            choice.addProperty("finish_reason", finishReason);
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
        http.start();
        return http;
    }

    private static MCAgentConfig.Llm llm(HttpServer server) {
        MCAgentConfig.Llm llm = new MCAgentConfig.Llm();
        llm.baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
        llm.apiKey = "test-key";
        llm.model = "test-model";
        return llm;
    }

    private static JsonObject message(String role, String content) {
        JsonObject message = new JsonObject();
        message.addProperty("role", role);
        message.addProperty("content", content);
        return message;
    }
}
