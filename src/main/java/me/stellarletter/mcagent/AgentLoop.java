package me.stellarletter.mcagent;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonObject;

/** Multi-step, native-tool-calling agent loop. Called only from the agent worker thread. */
public final class AgentLoop {
    /** Rules appended to the system prompt only for LLM-activated full-group rounds. */
    static final String PROACTIVE_RULES = """
            【主动激活】本轮不是通过 @ 机器人触发的：系统判断这条群消息里提到了你，因此发起了这一轮。你可以决定是否发言：只有调用 send_group_message 工具才会真正把消息发到当前群；不调用则本轮保持安静，最终输出不会发送给群。发言属于 QQ 主动消息，受平台频率与每日额度限制；只在确实需要回应时简短发言，不要重复已经说过的话，不要提及本提示。本轮没有 sudo 授权，不要尝试使用 sudo 或声称已使用 sudo。
            """;
    private final AgentModel model;
    private final ToolRegistry tools;
    private final ToolInvoker toolInvoker;
    private final ConversationStore conversations;
    private final MCAgentConfig.Agent config;
    private final MCAgentPrompts.Content prompts;
    private final KnowledgeBaseStore knowledge;
    private final MemoryStore memory;
    private final MemorySummaryStore summaries;
    private final MemoryMaintenance maintenance;
    private final WorkspaceStore workspace;

    public AgentLoop(AgentModel model, ToolRegistry tools, ToolInvoker toolInvoker,
                     ConversationStore conversations, MCAgentConfig.Agent config,
                     MCAgentPrompts.Content prompts) {
        this(model, tools, toolInvoker, conversations, config, prompts, null);
    }

    public AgentLoop(AgentModel model, ToolRegistry tools, ToolInvoker toolInvoker,
                     ConversationStore conversations, MCAgentConfig.Agent config,
                     MCAgentPrompts.Content prompts, KnowledgeBaseStore knowledge) {
        this(model, tools, toolInvoker, conversations, config, prompts, knowledge, null, null, null, null);
    }

    public AgentLoop(AgentModel model, ToolRegistry tools, ToolInvoker toolInvoker,
                     ConversationStore conversations, MCAgentConfig.Agent config,
                     MCAgentPrompts.Content prompts, KnowledgeBaseStore knowledge,
                     MemoryStore memory, MemorySummaryStore summaries, MemoryMaintenance maintenance) {
        this(model, tools, toolInvoker, conversations, config, prompts, knowledge, memory, summaries,
                maintenance, null);
    }

    public AgentLoop(AgentModel model, ToolRegistry tools, ToolInvoker toolInvoker,
                     ConversationStore conversations, MCAgentConfig.Agent config,
                     MCAgentPrompts.Content prompts, KnowledgeBaseStore knowledge,
                     MemoryStore memory, MemorySummaryStore summaries, MemoryMaintenance maintenance,
                     WorkspaceStore workspace) {
        this.model = model;
        this.tools = tools;
        this.toolInvoker = toolInvoker;
        this.conversations = conversations;
        this.config = config;
        this.prompts = prompts;
        this.knowledge = knowledge;
        this.memory = memory;
        this.summaries = summaries;
        this.maintenance = maintenance;
        this.workspace = workspace;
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
        if (memory != null) {
            String summary = null;
            if (summaries != null) {
                summary = summaries.textFor(key, System.currentTimeMillis());
            }
            String memoryBlock = memory.renderPromptBlock(request, summary);
            if (!memoryBlock.isBlank()) {
                systemPrompt = systemPrompt + "\n\n" + memoryBlock;
            }
        }
        if (workspace != null) {
            systemPrompt = systemPrompt + "\n\n" + WorkspaceStore.PROMPT_RULES;
        }
        if (request.proactive()) {
            systemPrompt = systemPrompt + "\n\n" + PROACTIVE_RULES;
        }
        String bindNote = bindNote(request.bindings());
        String identityNote;
        if (request.authRole() != null) {
            StringBuilder sudoNote = new StringBuilder(request.sudo()
                    ? "本轮 sudo 授权=已使用，允许 execute_game_command 的 command 字段执行白名单外命令"
                    : "本轮 sudo 授权=未使用，只能执行白名单命令");
            if (workspace != null) {
                sudoNote.append(request.sudo()
                        ? "；文件工具可使用 scope=shared、safe、any（any 限服务器目录内），并可用 workspace_delete 删除"
                        : "；文件工具可使用 scope=shared、safe，不能使用 scope=any，也不能删除文件");
            }
            sudoNote.append("。");
            identityNote = "系统身份备注：当前 QQ 发言者已通过服务端控制台认证为"
                    + request.authRole().label() + "（与游戏内账号/OP 独立）；" + sudoNote + bindNote;
        } else {
            identityNote = "系统身份备注：当前 QQ 发言者尚未通过服务端控制台认证；本轮不能使用 /sudo，也不能执行白名单外命令"
                    + (workspace != null ? "；文件工具只能使用 scope=shared" : "") + "；" + bindNote;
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
        messages.add(message("user", MCAgentPrompts.renderUserMessage(prompts, nickname, request.content())));

        DetailedLog.event("prompt", "message=" + request.messageId() + " system=" + DetailedLog.clip(systemPrompt, 8000));
        List<ToolSpec> toolSpecs = tools.specs(request);
        StringBuilder sentText = new StringBuilder();
        int toolCallsUsed = 0;
        for (int step = 1; step <= config.maxSteps; step++) {
            long remainingNanos = deadlineNanos - System.nanoTime();
            if (remainingNanos <= 1_000_000L) {
                throw new Exception("agent request timed out");
            }
            DetailedLog.event("model-request", "message=" + request.messageId() + " step=" + step
                    + " messages=" + messages.size()
                    + " tools=" + toolSpecs.stream().map(ToolSpec::name).toList()
                    + " remainingMs=" + (remainingNanos / 1_000_000L));
            long modelStartedNanos = System.nanoTime();
            ModelTurn turn = model.complete(messages, toolSpecs, Duration.ofNanos(remainingNanos));
            if (turn == null) {
                throw new Exception("model returned no turn");
            }
            DetailedLog.event("model-turn", "message=" + request.messageId() + " step=" + step
                    + " elapsedMs=" + ((System.nanoTime() - modelStartedNanos) / 1_000_000L)
                    + " content=" + DetailedLog.clip(turn.content(), 4000)
                    + " toolCalls=" + turn.toolCalls().stream()
                    .map(call -> call.name() + "(" + DetailedLog.clip(call.argumentsJson(), 1000) + ")")
                    .toList());

            if (!turn.hasToolCalls()) {
                String finalText = turn.content() == null ? "" : turn.content().trim();
                if (finalText.isEmpty() && !request.proactive()) {
                    throw new Exception("model returned an empty final reply");
                }
                if (request.proactive()) {
                    // Only what the model explicitly sent via send_group_message is a reply.
                    // A silent round (no send tool call) leaves no assistant history entry.
                    String sent = sentText.toString().trim();
                    DetailedLog.event("proactive", "message=" + request.messageId()
                            + " sent=" + !sent.isEmpty() + " text=" + DetailedLog.clip(sent, 4000));
                    if (!sent.isEmpty()) {
                        if (config.history.enabled) {
                            conversations.appendExchange(key, request.content(), sent, System.currentTimeMillis());
                        }
                        if (maintenance != null) {
                            maintenance.afterExchange(key, request.messageId());
                        }
                    }
                } else {
                    if (config.history.enabled) {
                        conversations.appendExchange(key, request.content(), finalText, System.currentTimeMillis());
                    }
                    if (maintenance != null) {
                        maintenance.afterExchange(key, request.messageId());
                    }
                }
                return finalText;
            }

            if (toolCallsUsed + turn.toolCalls().size() > config.maxToolCalls) {
                throw new Exception("agent tool-call limit reached");
            }
            messages.add(turn.assistantMessage());
            for (ToolCall call : turn.toolCalls()) {
                long toolStartedNanos = System.nanoTime();
                ToolResult result = toolInvoker.execute(call, request);
                if (request.proactive() && ProactiveSendTool.NAME.equals(call.name())
                        && result.ok() && result.data() != null) {
                    String sent = GroupAtMessage.str(result.data(), "sent", "");
                    if (!sent.isBlank()) {
                        sentText.append(sent);
                    }
                }
                DetailedLog.event("tool-result", "message=" + request.messageId() + " step=" + step
                        + " tool=" + call.name()
                        + " elapsedMs=" + ((System.nanoTime() - toolStartedNanos) / 1_000_000L)
                        + " args=" + DetailedLog.clip(call.argumentsJson(), 2000)
                        + " result=" + DetailedLog.clip(result.toJson(), 4000));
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
