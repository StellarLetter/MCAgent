package me.stellarletter.mcagent;

@FunctionalInterface
public interface ToolInvoker {
    ToolResult execute(ToolCall call, AgentRequest request);
}
