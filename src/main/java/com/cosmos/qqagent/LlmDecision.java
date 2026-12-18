package com.cosmos.qqagent;

/**
 * Result of the model's intent decision. The model never supplies the online
 * count itself; that value is read from the running server after classification.
 */
public record LlmDecision(String action, String reply) {
    public static final String ONLINE_COUNT = "online_count";
    public static final String REPLY = "reply";

    public static LlmDecision onlineCount() {
        return new LlmDecision(ONLINE_COUNT, "");
    }

    public static LlmDecision reply(String text) {
        return new LlmDecision(REPLY, text == null ? "" : text);
    }
}
