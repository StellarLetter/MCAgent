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
    private final KnowledgeBaseStore knowledge;

    public AgentLoop(AgentModel model, ToolRegistry tools, ToolInvoker toolInvoker,
                     ConversationStore conversations, QQAgentConfig.Agent config,
                     QQAgentPrompts.Content prompts) {
        this(model, tools, toolInvoker, conversations, config, prompts, null);
    }

    public AgentLoop(AgentModel model, ToolRegistry tools, ToolInvoker toolInvoker,
                     ConversationStore conversations, QQAgentConfig.Agent config,
                     QQAgentPrompts.Content prompts, KnowledgeBaseStore knowledge) {
        this.model = model;
        this.tools = tools;
        this.toolInvoker = toolInvoker;
        this.conversations = conversations;
        this.config = config;
        this.prompts = prompts;
        this.knowledge = knowledge;
    }

    public String run(AgentRequest request) throws Exception {
        long deadlineNanos = System.nanoTime() + config.requestTimeoutSeconds * 1_000_000_000L;
        ConversationStore.Key key = new ConversationStore.Key(request.groupOpenId(), request.memberOpenId());

        List<JsonObject> messages = new ArrayList<>();
        String systemPrompt = prompts.systemPrompt();
        if (knowledge != null) {
            knowledge.refreshIfChanged();
            systemPrompt = systemPrompt + "\n\n" + knowledge.promptCatalog();
        }
        String bindNote = bindNote(request.bindings());
        String identityNote;
        if (request.authRole() != null) {
            String sudoNote = request.sudo()
                    ? "本轮 sudo 授权=已使用，允许 execute_game_command 的 command 字段执行白名单外命令。"
                    : "本轮 sudo 授权=未使用，只能执行白名单命令。";
            identityNote = "系统身份备注：当前 QQ 发言者已通过服务端控制台认证为"
                    + request.authRole().label() + "（与游戏内账号/OP 独立）；" + sudoNote + bindNote;
        } else {
            identityNote = "系统身份备注：当前 QQ 发言者尚未通过服务端控制台认证；本轮不能使用 /sudo，也不能执行白名单外命令；"
                    + bindNote;
        }
        systemPrompt = systemPrompt + "\n\n" + identityNote;
        messages.add(message("system", systemPrompt));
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

    /** Bound Minecraft account names; binding never grants permissions. */
    private static String bindNote(List<QQBindStore.Binding> bindings) {
        if (bindings == null || bindings.isEmpty()) {
            return "未绑定 Minecraft 游戏账号。";
        }
        List<String> names = new ArrayList<>();
        for (QQBindStore.Binding binding : bindings) {
            String name = TextSanitizer.cleanInput(binding.playerName(), 40);
            if (!name.isBlank()) {
                names.add("「" + name + "」");
            }
        }
        if (names.isEmpty()) {
            return "未绑定 Minecraft 游戏账号。";
        }
        return "已绑定 Minecraft 游戏账号：" + String.join("、", names)
                + "（绑定只关联身份，不授予 OP、sudo 或任何游戏权限）。";
    }
}
