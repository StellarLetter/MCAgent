package me.stellarletter.qqagent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;

class ExecuteGameCommandToolTest {
    @Test
    void toolSpecExposesWhitelistDescriptionsAndIds() {
        ExecuteGameCommandTool tool = tool();
        ToolSpec spec = tool.spec();

        assertEquals("execute_game_command", spec.name());
        assertTrue(spec.description().contains("列出在线玩家"));
        assertTrue(spec.description().contains("sudo"));
        assertEquals("list", spec.inputSchema()
                .getAsJsonObject("properties").getAsJsonObject("id")
                .getAsJsonArray("enum").get(0).getAsString());
        assertTrue(spec.inputSchema().getAsJsonObject("properties").has("command"));
        assertFalse(spec.inputSchema().has("required"));
        assertEquals(false, spec.readOnly());
    }

    @Test
    void rawCommandRequiresServerSideSudoContext() {
        ExecuteGameCommandTool tool = tool();
        JsonObject args = new JsonObject();
        args.addProperty("command", "say hello");
        AgentRequest request = new AgentRequest("message-1", "group-1", "member-1", "小明", "test");

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> tool.invoke(args, new ToolContext(null, request)));

        assertTrue(error.getMessage().contains("sudo"));
    }

    @Test
    void idAndCommandAreMutuallyExclusiveAndAtLeastOneIsRequired() {
        ExecuteGameCommandTool tool = tool();
        AgentRequest request = new AgentRequest("message-1", "group-1", "member-1", "小明", "test");
        ToolContext context = new ToolContext(null, request);

        JsonObject both = new JsonObject();
        both.addProperty("id", "list");
        both.addProperty("command", "say hello");
        assertThrows(IllegalArgumentException.class, () -> tool.invoke(both, context));
        assertThrows(IllegalArgumentException.class, () -> tool.invoke(new JsonObject(), context));
    }

    private static ExecuteGameCommandTool tool() {
        QQAgentConfig.GameCommands config = new QQAgentConfig.GameCommands();
        QQAgentConfig.GameCommand list = new QQAgentConfig.GameCommand();
        list.id = "list";
        list.description = "列出在线玩家";
        list.command = "list";
        config.commands.add(list);
        return new ExecuteGameCommandTool(new GameCommandCatalog(config));
    }
}
