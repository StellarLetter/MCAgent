package me.stellarletter.qqagent;

/** Immutable input for one agent run. All text passed here is already cleaned for length. */
public record AgentRequest(String messageId, String groupOpenId, String memberOpenId,
                           String nickname, String content, QQAuthRole authRole, boolean sudo) {
    public AgentRequest(String messageId, String groupOpenId, String memberOpenId,
                        String nickname, String content) {
        this(messageId, groupOpenId, memberOpenId, nickname, content, null, false);
    }

    public static AgentRequest from(GroupAtMessage message, String cleanedContent) {
        return new AgentRequest(message.id(), message.groupOpenId(), message.memberOpenId(),
                message.nickname(), cleanedContent);
    }
}
