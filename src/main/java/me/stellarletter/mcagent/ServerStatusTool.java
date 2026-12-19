package me.stellarletter.mcagent;

import com.google.gson.JsonObject;

import net.minecraft.server.MinecraftServer;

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
        MinecraftServer server = context.server();
        long now = System.currentTimeMillis();
        double mspt = server.getAverageTickTimeNanos() / 1_000_000.0;
        double tps = mspt <= 0.0 ? 20.0 : Math.min(20.0, 1000.0 / mspt);
        JsonObject result = new JsonObject();
        result.addProperty("online", server.getPlayerList().getPlayers().size());
        result.addProperty("maxPlayers", server.getPlayerList().getMaxPlayers());
        result.addProperty("tps", round2(tps));
        result.addProperty("mspt", round2(mspt));
        result.addProperty("uptimeSeconds", Math.max(0L, (now - startedAtMillis) / 1000L));
        return result;
    }

    private static double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
