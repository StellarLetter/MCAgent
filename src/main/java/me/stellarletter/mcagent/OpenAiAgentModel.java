package me.stellarletter.mcagent;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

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
    private static final Logger LOGGER = LoggerFactory.getLogger("MCAgent");
    private final MCAgentConfig.Llm config;
    private final HttpClient http;

    public OpenAiAgentModel(MCAgentConfig.Llm config) {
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
        requestBody.addProperty("max_tokens", config.maxOutputTokens);
        if (config.disableThinking) {
            // DeepSeek reasoning models (e.g. deepseek-flash) count reasoning tokens against
            // max_tokens; with a small budget the visible answer can be cut off or come back empty.
            JsonObject thinking = new JsonObject();
            thinking.addProperty("type", "disabled");
            requestBody.add("thinking", thinking);
        } else if (config.reasoningEffort != null && !config.reasoningEffort.isBlank()) {
            // Thinking stays on (provider default) with the requested strength.
            requestBody.addProperty("reasoning_effort", config.reasoningEffort);
        }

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

        long startedNanos = System.nanoTime();
        DetailedLog.event("llm-request", "model=" + config.model + " url=" + config.chatCompletionsUrl()
                + " messages=" + messages.size() + " tools=" + (tools == null ? 0 : tools.size())
                + " max_tokens=" + config.maxOutputTokens + " disableThinking=" + config.disableThinking
                + " reasoningEffort=" + (config.reasoningEffort == null || config.reasoningEffort.isBlank()
                        ? "(unset)" : config.reasoningEffort)
                + (config.disableThinking ? " (reasoning_effort not sent: thinking disabled)" : ""));
        HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        long elapsedMs = (System.nanoTime() - startedNanos) / 1_000_000L;
        DetailedLog.event("llm-http", "status=" + response.statusCode() + " elapsedMs=" + elapsedMs
                + " bodyLength=" + response.body().length());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            DetailedLog.event("llm-error", "status=" + response.statusCode() + " body=" + DetailedLog.clip(response.body(), 2000));
            throw requestFailed(response.statusCode(), response.body());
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
        String finishReason = GroupAtMessage.str(choice, "finish_reason", "");
        DetailedLog.event("llm-response", "finishReason=" + finishReason
                + " usage=" + (root.has("usage") ? root.get("usage").toString() : "{}")
                + " contentLength=" + content.codePointCount(0, content.length())
                + " reasoningLength=" + GroupAtMessage.str(message, "reasoning_content", "").codePointCount(0,
                GroupAtMessage.str(message, "reasoning_content", "").length())
                + " content=" + DetailedLog.clip(content, 4000)
                + " reasoning=" + DetailedLog.clip(GroupAtMessage.str(message, "reasoning_content", ""), 1500)
                + " toolCalls=" + toolCalls.stream()
                .map(call -> call.name() + "(" + DetailedLog.clip(call.argumentsJson(), 1000) + ")")
                .toList());
        if ("length".equals(finishReason)) {
            if (toolCalls.isEmpty() && content.isBlank()) {
                throw new IOException("LLM output hit max_tokens (finish_reason=length) before any answer; "
                        + "raise llm.maxOutputTokens or set llm.disableThinking=true");
            }
            LOGGER.warn("MCAgent LLM response was cut off (finish_reason=length); "
                    + "raise llm.maxOutputTokens or set llm.disableThinking=true");
            if (!content.isBlank()) {
                content = content.stripTrailing() + "…";
            }
        }
        if (toolCalls.isEmpty() && content.isBlank()) {
            throw new IOException("LLM returned an empty message");
        }
        return new ModelTurn(message, toolCalls, content);
    }

    private IOException requestFailed(int status, String body) {
        String upstream = abbreviate(body);
        if (status == 401) {
            String hint = config.apiKey == null || config.apiKey.isBlank()
                    ? "未配置 API key（llm.apiKey 为空），请在 MCAgent 配置文件中填写 llm.apiKey，或设置环境变量"
                            + " MCAGENT_LLM_API_KEY / DEEPSEEK_API_KEY"
                    : "API key 无效、已过期或与服务不匹配，请检查 llm.apiKey、环境变量"
                            + " MCAGENT_LLM_API_KEY / DEEPSEEK_API_KEY";
            return new LlmAuthException("LLM 鉴权失败（HTTP 401）：" + hint
                    + "（当前 baseUrl=" + config.baseUrl + "）。上游响应：" + upstream);
        }
        if (status == 402) {
            return new LlmAuthException("LLM 账户余额不足（HTTP 402）：请为当前 API key 对应的账户充值（当前 baseUrl="
                    + config.baseUrl + "）。上游响应：" + upstream);
        }
        if (status == 403) {
            return new LlmAuthException("LLM 访问被拒绝（HTTP 403）：当前 API key 无权访问该接口或模型"
                    + "（可能受账户或 IP 限制），请检查 llm.apiKey / 环境变量与 baseUrl=" + config.baseUrl
                    + "。上游响应：" + upstream);
        }
        return new IOException("LLM HTTP " + status + ": " + upstream);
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
