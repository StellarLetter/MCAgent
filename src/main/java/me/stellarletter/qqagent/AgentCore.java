package me.stellarletter.qqagent;

import java.util.List;
import java.util.function.BiFunction;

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
    private final BiFunction<String, String, QQAuthRole> authRoles;
    private final BiFunction<String, String, List<QQBindStore.Binding>> bindings;
    private volatile boolean active = true;

    public AgentCore(AgentLoop loop, ReplySender sender, int maxInputCodePoints, int maxReplyCodePoints) {
        this(loop, sender, maxInputCodePoints, maxReplyCodePoints, (group, member) -> null);
    }

    public AgentCore(AgentLoop loop, ReplySender sender, int maxInputCodePoints, int maxReplyCodePoints,
                     BiFunction<String, String, QQAuthRole> authRoles) {
        this(loop, sender, maxInputCodePoints, maxReplyCodePoints, authRoles,
                (group, member) -> List.of());
    }

    public AgentCore(AgentLoop loop, ReplySender sender, int maxInputCodePoints, int maxReplyCodePoints,
                     BiFunction<String, String, QQAuthRole> authRoles,
                     BiFunction<String, String, List<QQBindStore.Binding>> bindings) {
        this.loop = loop;
        this.sender = sender;
        this.maxInputCodePoints = maxInputCodePoints;
        this.maxReplyCodePoints = maxReplyCodePoints;
        this.authRoles = authRoles;
        this.bindings = bindings == null ? (group, member) -> List.of() : bindings;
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
        QQAuthRole role = authRoles.apply(message.groupOpenId(), message.memberOpenId());
        boolean sudo = false;
        if (hasSudoPrefix(input)) {
            if (role == null) {
                // Do not let an unauthenticated message reach the model with a sudo-looking prefix.
                send(message, "你的 QQ 账号还没有通过服务器控制台认证，不能使用 /sudo。");
                return;
            }
            String rest = input.substring(5).trim();
            if (rest.isEmpty()) {
                send(message, "用法：/sudo <请求内容>");
                return;
            }
            input = rest;
            sudo = true;
        }
        AgentRequest request = new AgentRequest(message.id(), message.groupOpenId(), message.memberOpenId(),
                message.nickname(), input, role, sudo, bindings.apply(message.groupOpenId(), message.memberOpenId()));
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

    private static boolean hasSudoPrefix(String text) {
        if (text.length() < 5 || !text.regionMatches(true, 0, "/sudo", 0, 5)) {
            return false;
        }
        return text.length() == 5 || Character.isWhitespace(text.charAt(5));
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
