package me.stellarletter.qqagent;

import java.util.List;

import com.google.gson.JsonObject;

/**
 * A model response. {@code assistantMessage} is the raw message object so it
 * can be appended back verbatim (including optional reasoning fields).
 */
public record ModelTurn(JsonObject assistantMessage, List<ToolCall> toolCalls, String content) {
    public boolean hasToolCalls() {
        return toolCalls != null && !toolCalls.isEmpty();
    }
}
