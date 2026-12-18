package me.stellarletter.qqagent;

/**
 * Immutable input for one agent run. All text passed here is already cleaned
 * for length. {@code knowledge} is per-request mutable read tracking (entries
 * and command roots read this turn).
 */
public record AgentRequest(String messageId, String groupOpenId, String memberOpenId,
                           String nickname, String content, QQAuthRole authRole, boolean sudo,
                           RequestKnowledge knowledge) {
    public AgentRequest {
        knowledge = knowledge == null ? new RequestKnowledge() : knowledge;
    }

    public AgentRequest(String messageId, String groupOpenId, String memberOpenId,
                        String nickname, String content, QQAuthRole authRole, boolean sudo) {
        this(messageId, groupOpenId, memberOpenId, nickname, content, authRole, sudo, new RequestKnowledge());
    }

    public AgentRequest(String messageId, String groupOpenId, String memberOpenId,
                        String nickname, String content) {
        this(messageId, groupOpenId, memberOpenId, nickname, content, null, false, new RequestKnowledge());
    }

    public static AgentRequest from(GroupAtMessage message, String cleanedContent) {
        return new AgentRequest(message.id(), message.groupOpenId(), message.memberOpenId(),
                message.nickname(), cleanedContent);
    }
}
