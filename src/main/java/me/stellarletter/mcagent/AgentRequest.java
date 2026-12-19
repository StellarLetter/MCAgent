package me.stellarletter.mcagent;

import java.util.List;

/**
 * Immutable input for one agent run. All text passed here is already cleaned
 * for length. {@code knowledge} is per-request mutable read tracking (entries
 * and command roots read this turn). {@code bindings} lists the Minecraft
 * accounts bound to the speaking QQ identity (possibly none or several).
 * {@code proactive} marks a round started by a full-group message that an LLM
 * judged as mentioning the bot; such a round may send at most what the model
 * explicitly sends through {@code send_group_message}, and never sends a final
 * text reply. It also never carries sudo authorization.
 */
public record AgentRequest(String messageId, String groupOpenId, String memberOpenId,
                           String nickname, String content, QQAuthRole authRole, boolean sudo,
                           RequestKnowledge knowledge, List<QQBindStore.Binding> bindings,
                           boolean proactive) {
    /** Synthetic channel id used for in-game chat rounds (never a real QQ group_openid). */
    public static final String GAME_GROUP_ID = "mcagent:game-chat";

    public boolean isGame() {
        return GAME_GROUP_ID.equals(groupOpenId);
    }

    public AgentRequest {
        knowledge = knowledge == null ? new RequestKnowledge() : knowledge;
        bindings = bindings == null ? List.of() : List.copyOf(bindings);
    }

    public AgentRequest(String messageId, String groupOpenId, String memberOpenId,
                        String nickname, String content, QQAuthRole authRole, boolean sudo,
                        RequestKnowledge knowledge, List<QQBindStore.Binding> bindings) {
        this(messageId, groupOpenId, memberOpenId, nickname, content, authRole, sudo, knowledge, bindings, false);
    }

    public AgentRequest(String messageId, String groupOpenId, String memberOpenId,
                        String nickname, String content, QQAuthRole authRole, boolean sudo,
                        RequestKnowledge knowledge) {
        this(messageId, groupOpenId, memberOpenId, nickname, content, authRole, sudo, knowledge,
                List.of(), false);
    }

    public AgentRequest(String messageId, String groupOpenId, String memberOpenId,
                        String nickname, String content, QQAuthRole authRole, boolean sudo,
                        List<QQBindStore.Binding> bindings) {
        this(messageId, groupOpenId, memberOpenId, nickname, content, authRole, sudo,
                new RequestKnowledge(), bindings, false);
    }

    public AgentRequest(String messageId, String groupOpenId, String memberOpenId,
                        String nickname, String content, QQAuthRole authRole, boolean sudo) {
        this(messageId, groupOpenId, memberOpenId, nickname, content, authRole, sudo,
                new RequestKnowledge(), List.of(), false);
    }

    public AgentRequest(String messageId, String groupOpenId, String memberOpenId,
                        String nickname, String content) {
        this(messageId, groupOpenId, memberOpenId, nickname, content, null, false,
                new RequestKnowledge(), List.of(), false);
    }

    public static AgentRequest from(GroupAtMessage message, String cleanedContent) {
        return new AgentRequest(message.id(), message.groupOpenId(), message.memberOpenId(),
                message.nickname(), cleanedContent);
    }

    /** A proactive activation round for one full-group message; never sudo. */
    public static AgentRequest proactive(GroupAtMessage message, String cleanedContent,
                                         QQAuthRole authRole, List<QQBindStore.Binding> bindings) {
        return new AgentRequest(message.id(), message.groupOpenId(), message.memberOpenId(),
                message.nickname(), cleanedContent, authRole, false, new RequestKnowledge(),
                bindings, true);
    }
}
