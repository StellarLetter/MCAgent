package me.stellarletter.qqagent;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Worker-side coordinator: cleans the input, runs the agent loop, and turns its
 * result into one QQ passive reply. It never touches the Minecraft server
 * thread; tools do that through ToolExecutor.
 */
public final class AgentCore {
    public static final String FALLBACK_REPLY = "助手暂时不可用，请稍后再试。";
    private static final Logger LOGGER = LoggerFactory.getLogger("QQAgent");

    private final AgentLoop loop;
    private final ReplySender sender;
    private final int maxInputCodePoints;
    private final int maxReplyCodePoints;
    private volatile boolean active = true;

    public AgentCore(AgentLoop loop, ReplySender sender, int maxInputCodePoints, int maxReplyCodePoints) {
        this.loop = loop;
        this.sender = sender;
        this.maxInputCodePoints = maxInputCodePoints;
        this.maxReplyCodePoints = maxReplyCodePoints;
    }

    /** Called when this runtime is being replaced by a reload or server shutdown. */
    public void close() {
        active = false;
    }

    public void handle(GroupAtMessage message) {
        if (!active) {
            return;
        }
        String input = TextSanitizer.cleanInput(message.content(), maxInputCodePoints);
        AgentRequest request = AgentRequest.from(message, input);
        try {
            String reply = loop.run(request);
            if (!active) {
                return;
            }
            send(message, reply);
        } catch (Exception e) {
            if (!active) {
                return;
            }
            LOGGER.warn("QQAgent agent failed for message {}: {}", message.id(), e.toString());
            send(message, FALLBACK_REPLY);
        }
    }

    private void send(GroupAtMessage message, String raw) {
        if (!active) {
            return;
        }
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
