package me.stellarletter.qqagent;

import net.minecraft.server.MinecraftServer;

/** Per-request context handed to a tool while it runs on the server thread. */
public record ToolContext(MinecraftServer server, AgentRequest request) {
}
