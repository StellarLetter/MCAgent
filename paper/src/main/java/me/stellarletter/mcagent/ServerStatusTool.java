package me.stellarletter.mcagent;

import com.google.gson.JsonObject;

import org.bukkit.Server;

/** Read-only snapshot used for online count / TPS questions. */
public final class ServerStatusTool implements AgentTool {
    private final long startedAtMillis;

    public ServerStatusTool(long startedAtMillis) {
        this.startedAtMillis = startedAtMillis;
    }

    @Override
    public ToolSpec spec() {
        JsonObject schema = new JsonObject();
        schema.addProperty("type", "object");
        schema.add("properties", new JsonObject());
        schema.addProperty("additionalProperties", false);
        return new ToolSpec(
                "get_server_status",
                "读取 Minecraft 服务器当前状态：在线人数、最大人数、TPS、MSPT、已运行秒数。只读，不修改服务器。",
                schema,
                true);
    }

    @Override
    public JsonObject invoke(JsonObject args, ToolContext context) {
        Server server = context.server();
        long now = System.currentTimeMillis();
        double[] tpsSamples = server.getTPS();
        double tps = tpsSamples.length == 0 ? 20.0 : tpsSamples[0];
        return snapshot(server.getOnlinePlayers().size(), server.getMaxPlayers(),
                tps, server.getAverageTickTime(), Math.max(0L, (now - startedAtMillis) / 1000L));
    }

    /** Pure snapshot builder so the Paper platform layer can be tested without a server. */
    static JsonObject snapshot(int online, int maxPlayers, double tps, double mspt, long uptimeSeconds) {
        JsonObject result = new JsonObject();
        result.addProperty("online", online);
        result.addProperty("maxPlayers", maxPlayers);
        result.addProperty("tps", round2(Math.min(20.0, Math.max(0.0, tps))));
        result.addProperty("mspt", round2(Math.max(0.0, mspt)));
        result.addProperty("uptimeSeconds", Math.max(0L, uptimeSeconds));
        return result;
    }

    private static double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
