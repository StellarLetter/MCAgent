package me.stellarletter.mcagent;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.google.gson.JsonObject;

/**
 * Platform-independent checks for the Paper tool adapters. The Paper classes
 * keep their knowledge gating and snapshot shaping pure so they can be tested
 * without a running Paper server.
 */
class PaperToolsTest {
    @TempDir
    Path tempDir;

    @Test
    void serverStatusSnapshotRoundsClampsAndKeepsTheReadmeFields() {
        JsonObject status = ServerStatusTool.snapshot(3, 20, 19.999, 50.126, 42);
        assertEquals(3, status.get("online").getAsInt());
        assertEquals(20, status.get("maxPlayers").getAsInt());
        assertEquals(20.0, status.get("tps").getAsDouble());
        assertEquals(50.13, status.get("mspt").getAsDouble());
        assertEquals(42L, status.get("uptimeSeconds").getAsLong());

        JsonObject clamped = ServerStatusTool.snapshot(0, 20, 25.0, -1.0, -5);
        assertEquals(20.0, clamped.get("tps").getAsDouble());
        assertEquals(0.0, clamped.get("mspt").getAsDouble());
        assertEquals(0L, clamped.get("uptimeSeconds").getAsLong());
    }

    @Test
    void serverStatusAndListPlayersToolsStayReadOnly() {
        ToolSpec status = new ServerStatusTool(0L).spec();
        assertEquals("get_server_status", status.name());
        assertTrue(status.readOnly());
        assertTrue(status.description().contains("TPS"));
        assertEquals(0, status.inputSchema().getAsJsonObject("properties").size());
        assertFalse(status.inputSchema().get("additionalProperties").getAsBoolean());

        ToolSpec players = new ListPlayersTool().spec();
        assertEquals("list_players", players.name());
        assertTrue(players.readOnly());
        assertEquals(0, players.inputSchema().getAsJsonObject("properties").size());
    }

    @Test
    void rawCommandRequiresServerSideSudoContext() {
        ExecuteGameCommandTool tool = new ExecuteGameCommandTool(catalog());
        JsonObject args = new JsonObject();
        args.addProperty("command", "say hello");
        AgentRequest request = new AgentRequest("message-1", "group-1", "member-1", "小明", "test");

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> tool.invoke(args, new ToolContext(null, request)));
        assertTrue(error.getMessage().contains("sudo"));
    }

    @Test
    void idAndCommandAreMutuallyExclusiveAndOneIsRequired() {
        ExecuteGameCommandTool tool = new ExecuteGameCommandTool(catalog());
        AgentRequest request = new AgentRequest("message-1", "group-1", "member-1", "小明", "test");
        ToolContext context = new ToolContext(null, request);

        JsonObject both = new JsonObject();
        both.addProperty("id", "list");
        both.addProperty("command", "say hello");
        assertThrows(IllegalArgumentException.class, () -> tool.invoke(both, context));
        IllegalArgumentException missing = assertThrows(IllegalArgumentException.class,
                () -> tool.invoke(new JsonObject(), context));
        assertTrue(missing.getMessage().contains("missing game command id or command"));
    }

    @Test
    void commandMayOnlyRunAfterItsEntryWasReadInThisRequest() throws Exception {
        KnowledgeBaseStore store = knowledge();
        ExecuteGameCommandTool tool = new ExecuteGameCommandTool(catalog(), store);
        AgentRequest request = new AgentRequest("message-1", "group-1", "member-1", "小明", "test");

        IllegalArgumentException missing = assertThrows(IllegalArgumentException.class,
                () -> tool.requireKnowledgeRead("list", request));
        assertTrue(missing.getMessage().contains("knowledge_read"));
        assertTrue(missing.getMessage().contains("list"));

        request.knowledge().markRead(store.entry("mc-commands", "list"));
        assertDoesNotThrow(() -> tool.requireKnowledgeRead("list", request));

        AgentRequest nextTurn = new AgentRequest("message-2", "group-1", "member-1", "小明", "test");
        assertThrows(IllegalArgumentException.class, () -> tool.requireKnowledgeRead("list", nextTurn));
    }

    @Test
    void missingKnowledgeEntryBlocksCommandAndExecuteNeedsInnerEntry() throws Exception {
        KnowledgeBaseStore store = knowledge();
        ExecuteGameCommandTool tool = new ExecuteGameCommandTool(catalog(), store);
        AgentRequest request = new AgentRequest("message-1", "group-1", "member-1", "小明", "test");

        IllegalArgumentException absent = assertThrows(IllegalArgumentException.class,
                () -> tool.requireKnowledgeRead("give @s stone", request));
        assertTrue(absent.getMessage().contains("缺少条目"));

        IllegalArgumentException execute = assertThrows(IllegalArgumentException.class,
                () -> tool.requireKnowledgeRead("execute as @a run give @s stone", request));
        assertTrue(execute.getMessage().contains("execute"));

        request.knowledge().markRead(store.entry("mc-commands", "execute"));
        IllegalArgumentException inner = assertThrows(IllegalArgumentException.class,
                () -> tool.requireKnowledgeRead("execute as @a run list", request));
        assertTrue(inner.getMessage().contains("list"));
        request.knowledge().markRead(store.entry("mc-commands", "list"));
        assertDoesNotThrow(() -> tool.requireKnowledgeRead("execute as @a run list", request));
    }

    @Test
    void worldEditDoubleSlashCommandUsesItsOwnEntry() throws Exception {
        KnowledgeBaseStore store = knowledge();
        ExecuteGameCommandTool tool = new ExecuteGameCommandTool(catalog(), store);
        AgentRequest request = new AgentRequest("message-1", "group-1", "member-1", "小明", "test");

        assertThrows(IllegalArgumentException.class, () -> tool.requireKnowledgeRead("//set stone", request));
        request.knowledge().markRead(store.entry("mc-commands", "//set"));
        assertDoesNotThrow(() -> tool.requireKnowledgeRead("//set stone", request));
    }

    @Test
    void jcodecVideoDecoderIsAvailableToThePaperRuntime() throws Exception {
        // JCodec is bundled unrelocated into the plugin jar; both jars must resolve.
        assertEquals("org.jcodec.api.FrameGrab", Class.forName("org.jcodec.api.FrameGrab").getName());
        assertEquals("org.jcodec.api.awt.AWTSequenceEncoder",
                Class.forName("org.jcodec.api.awt.AWTSequenceEncoder").getName());
    }

    @Test
    void dataFolderDefaultsMapLegacyWorkspacePathToFlatDirectory() {
        MCAgentConfig config = MCAgentConfig.defaults();
        assertEquals("mcagent/workspace", config.agent.workspace.rootDir);
        MCAgentServer.applyDataFolderDefaults(config);
        assertEquals("workspace", config.agent.workspace.rootDir);

        MCAgentConfig custom = MCAgentConfig.defaults();
        custom.agent.workspace.rootDir = "custom/ws";
        MCAgentServer.applyDataFolderDefaults(custom);
        assertEquals("custom/ws", custom.agent.workspace.rootDir);
    }

    private KnowledgeBaseStore knowledge() throws Exception {
        Path kb = tempDir.resolve("kb/mc-commands");
        Files.createDirectories(kb);
        Files.writeString(kb.resolve("base.json"),
                "{\"name\":\"我的世界游戏指令\",\"description\":\"测试\",\"role\":\"commands\"}",
                StandardCharsets.UTF_8);
        Files.writeString(kb.resolve("list.md"), """
                ---
                id: list
                title: /list
                command: list
                ---
                列出在线玩家。
                """, StandardCharsets.UTF_8);
        Files.writeString(kb.resolve("execute.md"), """
                ---
                id: execute
                title: /execute
                command: execute
                ---
                执行内部命令。
                """, StandardCharsets.UTF_8);
        Files.writeString(kb.resolve("set.md"), """
                ---
                id: //set
                title: //set
                command: //set
                ---
                设置方块。
                """, StandardCharsets.UTF_8);
        return new KnowledgeBaseStore(tempDir, new MCAgentConfig.Knowledge());
    }

    private static GameCommandCatalog catalog() {
        MCAgentConfig.GameCommands config = new MCAgentConfig.GameCommands();
        MCAgentConfig.GameCommand list = new MCAgentConfig.GameCommand();
        list.id = "list";
        list.description = "列出在线玩家";
        list.command = "list";
        config.commands.add(list);
        return new GameCommandCatalog(config);
    }
}
