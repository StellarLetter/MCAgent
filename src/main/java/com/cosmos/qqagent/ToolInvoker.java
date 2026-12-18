package com.cosmos.qqagent;

@FunctionalInterface
public interface ToolInvoker {
    ToolResult execute(ToolCall call, AgentRequest request);
}
