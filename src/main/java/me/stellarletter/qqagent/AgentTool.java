package me.stellarletter.qqagent;

import com.google.gson.JsonObject;

/**
 * A fixed tool. The executor schedules {@link #invoke} on the Minecraft server
 * thread; tools must be fast and read-only in v0.2.
 */
public interface AgentTool {
    ToolSpec spec();

    JsonObject invoke(JsonObject args, ToolContext context) throws Exception;
}
