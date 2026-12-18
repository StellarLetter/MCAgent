package me.stellarletter.qqagent;

import java.util.List;

/**
 * Immutable input for one agent run. All text passed here is already cleaned
 * for length. {@code knowledge} is per-request mutable read tracking (entries
 * and command roots read this turn). {@code bindings} lists the Minecraft
 * accounts bound to the speaking QQ identity (possibly none or several).
 */
public record AgentRequest(String messageId, String groupOpenId, String memberOpenId,
                           String nickname, String content, QQAuthRole authRole, boolean sudo,
                           RequestKnowledge knowledge, List<QQBindStore.Binding> bindings) {
    public AgentRequest {
        knowledge = knowledge == null ? new RequestKnowledge() : knowledge;
        bindings = bindings == null ? List.of() : List.copyOf(bindings);
    }

    public AgentRequest(String messageId, String groupOpenId, String memberOpenId,
                        String nickname, String content, QQAuthRole authRole, boolean sudo,
                        RequestKnowledge knowledge) {
        this(messageId, groupOpenId, memberOpenId, nickname, content, authRole, sudo, knowledge,
                List.of());
    }

    public AgentRequest(String messageId, String groupOpenId, String memberOpenId,
                        String nickname, String content, QQAuthRole authRole, boolean sudo,
                        List<QQBindStore.Binding> bindings) {
        this(messageId, groupOpenId, memberOpenId, nickname, content, authRole, sudo,
                new RequestKnowledge(), bindings);
    }

    public AgentRequest(String messageId, String groupOpenId, String memberOpenId,
                        String nickname, String content, QQAuthRole authRole, boolean sudo) {
        this(messageId, groupOpenId, memberOpenId, nickname, content, authRole, sudo,
                new RequestKnowledge(), List.of());
    }

    public AgentRequest(String messageId, String groupOpenId, String memberOpenId,
                        String nickname, String content) {
        this(messageId, groupOpenId, memberOpenId, nickname, content, null, false,
                new RequestKnowledge(), List.of());
    }

    public static AgentRequest from(GroupAtMessage message, String cleanedContent) {
        return new AgentRequest(message.id(), message.groupOpenId(), message.memberOpenId(),
                message.nickname(), cleanedContent);
    }
}
