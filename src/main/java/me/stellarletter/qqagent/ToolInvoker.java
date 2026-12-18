package me.stellarletter.qqagent;

@FunctionalInterface
public interface ToolInvoker {
    ToolResult execute(ToolCall call, AgentRequest request);
}
