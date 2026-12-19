package me.stellarletter.mcagent;

import com.google.gson.JsonObject;

/**
 * A fixed tool. By default the executor schedules {@link #invoke} on the
 * Minecraft server thread; tools must be fast and must not touch game state
 * from the agent worker. Tools that need no game state (e.g. memory) may
 * override {@link #runsOnServerThread()} and run on the agent worker instead.
 */
public interface AgentTool {
    ToolSpec spec();

    JsonObject invoke(JsonObject args, ToolContext context) throws Exception;

    /** False means invoke on the calling (agent worker) thread instead of server.execute(...). */
    default boolean runsOnServerThread() {
        return true;
    }

    /** False hides the tool from this round's model tool list and rejects direct calls. */
    default boolean availableFor(AgentRequest request) {
        return true;
    }
}
