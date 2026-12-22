package me.stellarletter.mcagent;

/**
 * Per-request context handed to a tool while it runs on the server thread.
 * Paper platform layer: the plugin replaces the Fabric {@code MinecraftServer}
 * handle, and {@link #server()} exposes the Bukkit server for game-state tools.
 */
public record ToolContext(MCAgentPlugin plugin, AgentRequest request) {
    public org.bukkit.Server server() {
        return plugin == null ? null : plugin.getServer();
    }
}
