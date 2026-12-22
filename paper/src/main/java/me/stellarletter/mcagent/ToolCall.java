package me.stellarletter.mcagent;

/** A function tool call returned by the model. argumentsJson is the raw JSON string. */
public record ToolCall(String id, String name, String argumentsJson) {
}
