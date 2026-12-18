package me.stellarletter.qqagent;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonObject;

/** Multi-step, native-tool-calling agent loop. Called only from the agent worker thread. */
public final class AgentLoop {
    private final AgentModel model;
    private final ToolRegistry tools;
    private final ToolInvoker toolInvoker;
    private final ConversationStore conversations;
    private final QQAgentConfig.Agent config;
    private final QQAgentPrompts.Content prompts;

    public AgentLoop(AgentModel model, ToolRegistry tools, ToolInvoker toolInvoker,
                     ConversationStore conversations, QQAgentConfig.Agent config,
                     QQAgentPrompts.Content prompts) {
        this.model = model;
        this.tools = tools;
        this.toolInvoker = toolInvoker;
        this.conversations = conversations;
        this.config = config;
        this.prompts = prompts;
    }

    public String run(AgentRequest request) throws Exception {
        long deadlineNanos = System.nanoTime() + config.requestTimeoutSeconds * 1_000_000_000L;
        ConversationStore.Key key = new ConversationStore.Key(request.groupOpenId(), request.memberOpenId());

        List<JsonObject> messages = new ArrayList<>();
        messages.add(message("system", prompts.systemPrompt()));
        if (config.history.enabled) {
            for (ConversationStore.Message history : conversations.recent(key, System.currentTimeMillis())) {
                messages.add(message(history.role(), history.content()));
            }
        }
        String nickname = TextSanitizer.cleanInput(request.nickname(), 40);
        if (nickname.isBlank()) {
            nickname = "群友";
        }
        messages.add(message("user", QQAgentPrompts.renderUserMessage(prompts, nickname, request.content())));

        int toolCallsUsed = 0;
        for (int step = 1; step <= config.maxSteps; step++) {
            long remainingNanos = deadlineNanos - System.nanoTime();
            if (remainingNanos <= 1_000_000L) {
                throw new Exception("agent request timed out");
            }
            ModelTurn turn = model.complete(messages, tools.specs(), Duration.ofNanos(remainingNanos));
            if (turn == null) {
                throw new Exception("model returned no turn");
            }

            if (!turn.hasToolCalls()) {
                String finalText = turn.content() == null ? "" : turn.content().trim();
                if (finalText.isEmpty()) {
                    throw new Exception("model returned an empty final reply");
                }
                if (config.history.enabled) {
                    conversations.appendExchange(key, request.content(), finalText, System.currentTimeMillis());
                }
                return finalText;
            }

            if (toolCallsUsed + turn.toolCalls().size() > config.maxToolCalls) {
                throw new Exception("agent tool-call limit reached");
            }
            messages.add(turn.assistantMessage());
            for (ToolCall call : turn.toolCalls()) {
                ToolResult result = toolInvoker.execute(call, request);
                JsonObject toolMessage = new JsonObject();
                toolMessage.addProperty("role", "tool");
                toolMessage.addProperty("tool_call_id", call.id());
                toolMessage.addProperty("name", call.name());
                toolMessage.addProperty("content", result.toJson());
                messages.add(toolMessage);
                toolCallsUsed++;
            }
        }
        throw new Exception("agent step limit reached");
    }

    private static JsonObject message(String role, String content) {
        JsonObject message = new JsonObject();
        message.addProperty("role", role);
        message.addProperty("content", content == null ? "" : content);
        return message;
    }
}
