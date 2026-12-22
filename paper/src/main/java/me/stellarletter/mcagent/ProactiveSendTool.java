package me.stellarletter.mcagent;

import java.util.List;
import java.util.function.BooleanSupplier;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/**
 * Lets the model send a QQ proactive (no {@code msg_id}) group message while
 * handling a proactive activation round. It is only available in such a round:
 * the tool is hidden from normal {@code @} rounds and the executor rejects it
 * there. The target group always comes from the server-side request, never
 * from tool arguments.
 */
public final class ProactiveSendTool implements AgentTool {
    public static final String NAME = "send_group_message";
    public static final String GAME_NAME = "send_game_message";
    public static final int MAX_PARTS = 5;

    private final ReplySender sender;
    private final ProactiveMessageLimiter limiter;
    private final int maxReplyCodePoints;
    private final BooleanSupplier stillActive;
    private final boolean game;

    public ProactiveSendTool(ReplySender sender, ProactiveMessageLimiter limiter, int maxReplyCodePoints) {
        this(sender, limiter, maxReplyCodePoints, () -> true);
    }

    public ProactiveSendTool(ReplySender sender, ProactiveMessageLimiter limiter, int maxReplyCodePoints,
                             BooleanSupplier stillActive) {
        this(sender, limiter, maxReplyCodePoints, stillActive, false);
    }

    public ProactiveSendTool(ReplySender sender, ProactiveMessageLimiter limiter, int maxReplyCodePoints,
                             BooleanSupplier stillActive, boolean game) {
        this.sender = sender;
        this.limiter = limiter;
        this.maxReplyCodePoints = maxReplyCodePoints;
        this.stillActive = stillActive == null ? () -> true : stillActive;
        this.game = game;
    }

    public static boolean isSendTool(String name) {
        return NAME.equals(name) || GAME_NAME.equals(name);
    }

    @Override
    public ToolSpec spec() {
        JsonObject schema = new JsonObject();
        schema.addProperty("type", "object");
        JsonObject properties = new JsonObject();
        JsonObject text = new JsonObject();
        text.addProperty("type", "string");
        text.addProperty("description", game
                ? "要发送到当前游戏内聊天的消息文本（纯文本，游戏内不渲染 Markdown）；会自动清洗并按长度分段"
                : "要发送到当前群的消息文本，支持 QQ Markdown；需要分条时用单独一行 --- 分隔；会自动清洗并按长度分段");
        properties.add("text", text);
        schema.add("properties", properties);
        JsonArray required = new JsonArray();
        required.add("text");
        schema.add("required", required);
        schema.addProperty("additionalProperties", false);
        if (game) {
            return new ToolSpec(GAME_NAME,
                    "在当前游戏内聊天频道主动发送一条消息。"
                            + "只在游戏内聊天主动激活轮次可用：本轮是系统判断游戏内非 @ 消息提到你后发起的，"
                            + "如果确实需要对这条消息发言，调用本工具发送；不需要发言就不要调用。"
                            + "本轮最终回复文字不会发给游戏内聊天。"
                            + "游戏内不渲染 Markdown，请用纯文本，不要使用 --- 分条标记；"
                            + "text 会按配置长度自动分成最多 " + MAX_PARTS + " 段。",
                    schema, false);
        }
        return new ToolSpec(NAME,
                "在当前群主动发送一条消息（QQ 主动消息，不带 msg_id，受平台频率与每日额度限制）。"
                        + "只在主动激活轮次可用：本轮是系统判断群消息提到你后发起的，如果确实需要对这条消息发言，"
                        + "调用本工具发送；不需要发言就不要调用。本轮最终回复文字不会发给群。"
                        + "text 支持 QQ Markdown；模型用单独一行 " + TextSanitizer.MESSAGE_SEPARATOR
                        + " 决定分条，超长部分由系统兜底拆分，最多 " + MAX_PARTS + " 条。",
                schema, false);
    }

    @Override
    public boolean runsOnServerThread() {
        return false;
    }

    @Override
    public boolean availableFor(AgentRequest request) {
        return request != null && request.proactive() && request.isGame() == game;
    }

    @Override
    public JsonObject invoke(JsonObject args, ToolContext context) {
        AgentRequest request = context == null ? null : context.request();
        if (request == null || !request.proactive() || request.isGame() != game) {
            return error(spec().name() + " is not available in this round");
        }
        if (!stillActive.getAsBoolean()) {
            return error("runtime is stopping");
        }
        String raw = GroupAtMessage.str(args, "text", "");
        String safe = TextSanitizer.sanitizeReply(raw);
        if (safe.isBlank()) {
            return error("text is empty after cleaning");
        }
        List<String> parts = TextSanitizer.splitReply(safe, maxReplyCodePoints, MAX_PARTS);
        if (parts.isEmpty()) {
            return error("nothing to send");
        }
        StringBuilder sent = new StringBuilder();
        String failure = "";
        int sentParts = 0;
        for (String part : parts) {
            if (!stillActive.getAsBoolean()) {
                failure = "runtime is stopping";
                break;
            }
            ProactiveMessageLimiter.Result budget =
                    limiter.tryAcquire(request.groupOpenId(), System.currentTimeMillis());
            if (!budget.allowed()) {
                failure = budget.reason();
                break;
            }
            try {
                // No msg_id: this counts as a QQ proactive message.
                sender.sendGroupMessage(request.groupOpenId(), part, null, 0);
                sent.append(part);
                sentParts++;
                DetailedLog.event("proactive-sent", "message=" + request.messageId()
                        + " part=" + sentParts + "/" + parts.size()
                        + " length=" + part.codePointCount(0, part.length())
                        + " text=" + DetailedLog.clip(part, 4000));
            } catch (Exception e) {
                String message = e instanceof QQApiException api && api.code() > 0
                        ? "QQ API error " + api.code() + ": " + api.getMessage()
                        : (e.getMessage() == null ? e.toString() : e.getMessage());
                limiter.recordError(message);
                DetailedLog.event("proactive-error", "message=" + request.messageId()
                        + " part=" + (sentParts + 1) + "/" + parts.size() + " error=" + message);
                failure = message;
                break;
            }
        }
        JsonObject result = new JsonObject();
        boolean ok = failure.isEmpty() && sentParts == parts.size();
        result.addProperty("ok", ok);
        result.addProperty("parts_sent", sentParts);
        result.addProperty("parts_total", parts.size());
        result.addProperty("sent", sent.toString());
        if (!failure.isEmpty()) {
            result.addProperty("error", failure);
        }
        return result;
    }

    private static JsonObject error(String message) {
        JsonObject result = new JsonObject();
        result.addProperty("ok", false);
        result.addProperty("parts_sent", 0);
        result.addProperty("sent", "");
        result.addProperty("error", message);
        return result;
    }
}
