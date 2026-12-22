package me.stellarletter.mcagent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

class WorkspaceToolsTest {
    @TempDir
    Path tempDir;

    @Test
    void toolSpecsExposeScopesAndRunOffTheServerThread() throws Exception {
        WorkspaceStore store = store();
        List<AgentTool> tools = List.of(
                new WorkspaceListTool(store), new WorkspaceReadTool(store), new WorkspaceWriteTool(store),
                new WorkspaceEditTool(store), new WorkspaceDeleteTool(store));
        List<String> names = List.of("workspace_list", "workspace_read", "workspace_write",
                "workspace_edit", "workspace_delete");
        for (int i = 0; i < tools.size(); i++) {
            ToolSpec spec = tools.get(i).spec();
            assertEquals(names.get(i), spec.name());
            assertFalse(tools.get(i).runsOnServerThread());
            assertEquals(false, spec.inputSchema().get("additionalProperties").getAsBoolean());
            JsonObject schema = spec.inputSchema();
            assertEquals("object", schema.get("type").getAsString());
            JsonObject scope = schema.getAsJsonObject("properties").getAsJsonObject("scope");
            assertEquals("string", scope.get("type").getAsString());
            JsonArray values = scope.getAsJsonArray("enum");
            assertEquals(3, values.size());
            assertEquals("shared", values.get(0).getAsString());
            assertEquals("safe", values.get(1).getAsString());
            assertEquals("any", values.get(2).getAsString());
            JsonArray required = schema.getAsJsonArray("required");
            assertEquals("scope", required.get(0).getAsString());
            assertEquals(!"workspace_list".equals(spec.name())
                    && !"workspace_read".equals(spec.name()), !spec.readOnly());
            assertTrue(spec.description().contains("sudo"));
        }
    }

    @Test
    void toolsReadWriteEditListAndDeleteWithServerSideAuthorization() throws Exception {
        WorkspaceStore store = store();
        AgentRequest guest = request(null, false);
        AgentRequest sudoAdmin = request(QQAuthRole.ADMIN, true);

        JsonObject writeArgs = new JsonObject();
        writeArgs.addProperty("scope", "shared");
        writeArgs.addProperty("path", "notes/a.txt");
        writeArgs.addProperty("content", "hello");
        JsonObject written = new WorkspaceWriteTool(store).invoke(writeArgs, new ToolContext(null, guest));
        assertTrue(written.get("created").getAsBoolean());

        JsonObject readArgs = new JsonObject();
        readArgs.addProperty("scope", "shared");
        readArgs.addProperty("path", "notes/a.txt");
        assertEquals("hello", new WorkspaceReadTool(store).invoke(readArgs, new ToolContext(null, guest))
                .get("content").getAsString());

        JsonObject editArgs = new JsonObject();
        editArgs.addProperty("scope", "shared");
        editArgs.addProperty("path", "notes/a.txt");
        editArgs.addProperty("old_text", "hello");
        editArgs.addProperty("new_text", "hello QQ");
        assertEquals(1, new WorkspaceEditTool(store).invoke(editArgs, new ToolContext(null, guest))
                .get("replacements").getAsInt());

        JsonObject listArgs = new JsonObject();
        listArgs.addProperty("scope", "shared");
        listArgs.addProperty("path", "notes");
        assertEquals(1, new WorkspaceListTool(store).invoke(listArgs, new ToolContext(null, guest))
                .getAsJsonArray("entries").size());

        JsonObject deleteArgs = new JsonObject();
        deleteArgs.addProperty("scope", "shared");
        deleteArgs.addProperty("path", "notes/a.txt");
        assertThrows(IllegalArgumentException.class,
                () -> new WorkspaceDeleteTool(store).invoke(deleteArgs, new ToolContext(null, guest)));
        assertThrows(IllegalArgumentException.class,
                () -> new WorkspaceDeleteTool(store).invoke(deleteArgs,
                        new ToolContext(null, request(QQAuthRole.ADMIN, false))));
        JsonObject deleted = new WorkspaceDeleteTool(store).invoke(deleteArgs, new ToolContext(null, sudoAdmin));
        assertEquals("file", deleted.get("deleted").getAsString());
        assertFalse(Files.exists(store.sharedRoot().resolve("notes/a.txt")));
    }

    @Test
    void toolsEnforceSafeAndAnyScopes() throws Exception {
        WorkspaceStore store = store();
        AgentRequest guest = request(null, false);
        AgentRequest admin = request(QQAuthRole.OWNER, false);
        AgentRequest sudoAdmin = request(QQAuthRole.OWNER, true);

        JsonObject safeArgs = new JsonObject();
        safeArgs.addProperty("scope", "safe");
        safeArgs.addProperty("path", "x.txt");
        assertThrows(IllegalArgumentException.class,
                () -> new WorkspaceWriteTool(store).invoke(withContent(safeArgs, "x"), new ToolContext(null, guest)));
        new WorkspaceWriteTool(store).invoke(withContent(safeArgs, "x"), new ToolContext(null, admin));

        JsonObject anyArgs = new JsonObject();
        anyArgs.addProperty("scope", "any");
        anyArgs.addProperty("path", "config/mcagent/workspace/safe/x.txt");
        assertThrows(IllegalArgumentException.class,
                () -> new WorkspaceReadTool(store).invoke(anyArgs, new ToolContext(null, admin)));
        assertEquals("x", new WorkspaceReadTool(store).invoke(anyArgs, new ToolContext(null, sudoAdmin))
                .get("content").getAsString());
    }

    private static JsonObject withContent(JsonObject args, String content) {
        args.addProperty("content", content);
        return args;
    }

    private WorkspaceStore store() {
        Path serverDir = tempDir.resolve("server");
        Path configDir = serverDir.resolve("config");
        try {
            Files.createDirectories(configDir);
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
        return new WorkspaceStore(configDir, configDir.resolve("mcagent"), serverDir, new MCAgentConfig.Workspace());
    }

    private static AgentRequest request(QQAuthRole role, boolean sudo) {
        return new AgentRequest("message-1", "group-1", "member-1", "小明", "test", role, sudo);
    }
}
