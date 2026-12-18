package me.stellarletter.qqagent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;

class ExecuteGameCommandToolTest {
    @Test
    void toolSpecExposesWhitelistDescriptionsAndIds() {
        QQAgentConfig.GameCommands config = new QQAgentConfig.GameCommands();
        QQAgentConfig.GameCommand list = new QQAgentConfig.GameCommand();
        list.id = "list";
        list.description = "列出在线玩家";
        list.command = "list";
        config.commands.add(list);

        ExecuteGameCommandTool tool = new ExecuteGameCommandTool(new GameCommandCatalog(config));
        ToolSpec spec = tool.spec();

        assertEquals("execute_game_command", spec.name());
        assertTrue(spec.description().contains("列出在线玩家"));
        assertEquals("list", spec.inputSchema()
                .getAsJsonObject("properties").getAsJsonObject("id")
                .getAsJsonArray("enum").get(0).getAsString());
        assertEquals(false, spec.readOnly());
    }
}
