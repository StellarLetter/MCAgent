package com.cosmos.qqagent;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The in-mod agent loop. It is called only from the dedicated agent executor,
 * never from the Minecraft server thread. The only server-thread interaction is
 * the {@link OnlineCountProvider} callback.
 */
public final class AgentCore {
    public static final String FALLBACK_REPLY = "助手暂时不可用，请稍后再试。";
    private static final Logger LOGGER = LoggerFactory.getLogger("QQAgent");

    private final ChatModel model;
    private final OnlineCountProvider onlineCount;
    private final ReplySender sender;
    private final int maxInputCodePoints;
    private final int maxReplyCodePoints;

    public AgentCore(ChatModel model, OnlineCountProvider onlineCount, ReplySender sender,
                     int maxInputCodePoints, int maxReplyCodePoints) {
        this.model = model;
        this.onlineCount = onlineCount;
        this.sender = sender;
        this.maxInputCodePoints = maxInputCodePoints;
        this.maxReplyCodePoints = maxReplyCodePoints;
    }

    public void handle(GroupAtMessage message) {
        String input = TextSanitizer.cleanInput(message.content(), maxInputCodePoints);
        try {
            LlmDecision decision = model.analyze(message.nickname(), input);
            if (decision == null) {
                throw new IllegalStateException("model returned no decision");
            }
            String reply;
            if (LlmDecision.ONLINE_COUNT.equals(decision.action())) {
                int count = onlineCount.onlineCount();
                reply = "当前在线 " + count + " 人。";
            } else if (LlmDecision.REPLY.equals(decision.action())) {
                reply = decision.reply();
                if (reply == null || reply.isBlank()) {
                    reply = "我在。";
                }
            } else {
                throw new IllegalStateException("unknown model action: " + decision.action());
            }
            send(message, reply);
        } catch (Exception e) {
            LOGGER.warn("QQAgent model/count failed for message {}: {}", message.id(), e.toString());
            send(message, FALLBACK_REPLY);
        }
    }

    private void send(GroupAtMessage message, String raw) {
        String safe = TextSanitizer.sanitizeReply(raw, maxReplyCodePoints);
        if (safe.isBlank()) {
            safe = FALLBACK_REPLY;
        }
        try {
            sender.sendGroupMessage(message.groupOpenId(), safe, message.id(), 1);
        } catch (Exception e) {
            // message.id() is not sensitive; keep the group openid out of ordinary logs.
            LOGGER.warn("QQAgent reply failed for message {}: {}", message.id(), e.toString());
        }
    }
}
