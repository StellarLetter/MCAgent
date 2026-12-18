package me.stellarletter.qqagent;

import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/** Read-only list of online player names; no UUID, IP, coordinates or inventory. */
public final class ListPlayersTool implements AgentTool {
    @Override
    public ToolSpec spec() {
        JsonObject schema = new JsonObject();
        schema.addProperty("type", "object");
        schema.add("properties", new JsonObject());
        schema.addProperty("additionalProperties", false);
        return new ToolSpec(
                "list_players",
                "列出当前在线的 Minecraft 玩家名（只读，不含 UUID、IP、坐标、背包）。",
                schema,
                true);
    }

    @Override
    public JsonObject invoke(JsonObject args, ToolContext context) {
        MinecraftServer server = context.server();
        List<String> names = server.getPlayerList().getPlayers().stream()
                .map(ServerPlayer::getScoreboardName)
                .sorted()
                .toList();
        JsonArray players = new JsonArray();
        for (String name : names) {
            players.add(name);
        }
        JsonObject result = new JsonObject();
        result.addProperty("count", names.size());
        result.add("players", players);
        return result;
    }
}
