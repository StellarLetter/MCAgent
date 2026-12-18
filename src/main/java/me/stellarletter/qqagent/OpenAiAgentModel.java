package me.stellarletter.qqagent;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * OpenAI-compatible chat-completions client with native tool calling. The
 * assistant tool-call message is returned raw so the loop can replay it
 * verbatim, including provider-specific reasoning fields.
 */
public final class OpenAiAgentModel implements AgentModel {
    private final QQAgentConfig.Llm config;
    private final HttpClient http;

    public OpenAiAgentModel(QQAgentConfig.Llm config) {
        this.config = config;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(Math.min(10, config.timeoutSeconds)))
                .version(HttpClient.Version.HTTP_1_1)
                .build();
    }

    @Override
    public ModelTurn complete(List<JsonObject> messages, List<ToolSpec> tools, Duration timeout) throws Exception {
        JsonObject requestBody = new JsonObject();
        requestBody.addProperty("model", config.model);
        JsonArray messageArray = new JsonArray();
        for (JsonObject message : messages) {
            messageArray.add(message);
        }
        requestBody.add("messages", messageArray);
        if (tools != null && !tools.isEmpty()) {
            requestBody.add("tools", toolDefinitions(tools));
            requestBody.addProperty("tool_choice", "auto");
        }
        requestBody.addProperty("stream", false);
        requestBody.addProperty("temperature", 0.2);
        requestBody.addProperty("max_tokens", 512);

        Duration configured = Duration.ofSeconds(config.timeoutSeconds);
        Duration effective = timeout == null || timeout.compareTo(configured) > 0 ? configured : timeout;
        if (effective.isZero() || effective.isNegative()) {
            throw new IOException("model request timeout already exhausted");
        }

        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(config.chatCompletionsUrl()))
                .timeout(effective)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(requestBody.toString(), StandardCharsets.UTF_8));
        if (config.apiKey != null && !config.apiKey.isBlank()) {
            request.header("Authorization", "Bearer " + config.apiKey);
        }

        HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IOException("LLM HTTP " + response.statusCode() + ": " + abbreviate(response.body()));
        }

        JsonElement parsed;
        try {
            parsed = JsonParser.parseString(response.body());
        } catch (RuntimeException e) {
            throw new IOException("LLM returned non-JSON HTTP body: " + abbreviate(response.body()), e);
        }
        if (!parsed.isJsonObject()) {
            throw new IOException("LLM response is not a JSON object");
        }
        JsonObject root = parsed.getAsJsonObject();
        if (root.has("error")) {
            throw new IOException("LLM error: " + abbreviate(root.get("error").toString()));
        }
        JsonArray choices = root.getAsJsonArray("choices");
        if (choices == null || choices.isEmpty()) {
            throw new IOException("LLM response has no choices");
        }
        JsonObject choice = choices.get(0).getAsJsonObject();
        JsonObject message = choice.has("message") && choice.get("message").isJsonObject()
                ? choice.getAsJsonObject("message") : null;
        if (message == null) {
            throw new IOException("LLM response has no message");
        }

        String content = GroupAtMessage.str(message, "content", "");
        List<ToolCall> toolCalls = parseToolCalls(message);
        if (toolCalls.isEmpty() && content.isBlank()) {
            throw new IOException("LLM returned an empty message");
        }
        return new ModelTurn(message, toolCalls, content);
    }

    private static JsonArray toolDefinitions(List<ToolSpec> tools) {
        JsonArray definitions = new JsonArray();
        for (ToolSpec spec : tools) {
            JsonObject function = new JsonObject();
            function.addProperty("name", spec.name());
            function.addProperty("description", spec.description());
            function.add("parameters", spec.inputSchema());

            JsonObject definition = new JsonObject();
            definition.addProperty("type", "function");
            definition.add("function", function);
            definitions.add(definition);
        }
        return definitions;
    }

    private static List<ToolCall> parseToolCalls(JsonObject message) throws IOException {
        List<ToolCall> calls = new ArrayList<>();
        JsonElement element = message.get("tool_calls");
        if (element == null || element.isJsonNull()) {
            return calls;
        }
        if (!element.isJsonArray()) {
            throw new IOException("LLM tool_calls is not an array");
        }
        for (JsonElement item : element.getAsJsonArray()) {
            if (!item.isJsonObject()) {
                throw new IOException("LLM tool call is not an object");
            }
            JsonObject call = item.getAsJsonObject();
            String id = GroupAtMessage.str(call, "id", "");
            JsonObject function = call.has("function") && call.get("function").isJsonObject()
                    ? call.getAsJsonObject("function") : null;
            String name = function == null ? "" : GroupAtMessage.str(function, "name", "");
            if (id.isBlank() || name.isBlank()) {
                throw new IOException("LLM tool call is missing id or name");
            }
            String arguments = "{}";
            if (function != null && function.has("arguments") && !function.get("arguments").isJsonNull()) {
                JsonElement args = function.get("arguments");
                if (args.isJsonPrimitive() && args.getAsJsonPrimitive().isString()) {
                    arguments = args.getAsString();
                } else {
                    arguments = args.toString();
                }
            }
            calls.add(new ToolCall(id, name, arguments));
        }
        return List.copyOf(calls);
    }

    private static String abbreviate(String text) {
        if (text == null) {
            return "";
        }
        return text.length() <= 300 ? text : text.substring(0, 300) + "...";
    }
}
