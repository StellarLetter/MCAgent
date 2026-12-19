package me.stellarletter.qqagent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.google.gson.JsonObject;

class MemoryToolsTest {
    @TempDir
    Path dir;

    private static AgentRequest request(String member) {
        return new AgentRequest("msg-1", "group-1", member, "nick", "hi");
    }

    private static AgentRequest adminRequest() {
        return new AgentRequest("msg-2", "group-1", "admin-1", "admin", "hi", QQAuthRole.OWNER, false);
    }

    @Test
    void saveSearchAndForgetOnlyTouchOwnMemory() {
        MemoryStore store = new MemoryStore(dir, new QQAgentConfig.Memory());
        MemorySaveTool save = new MemorySaveTool(store);
        JsonObject saveArgs = new JsonObject();
        saveArgs.addProperty("text", "喜欢末影龙");
        saveArgs.addProperty("kind", "preference");
        saveArgs.addProperty("importance", 4);
        JsonObject saved = save.invoke(saveArgs, new ToolContext(null, request("member-1")));
        assertEquals("created", saved.get("action").getAsString());
        assertEquals("user", saved.get("scope").getAsString());
        String id = saved.get("id").getAsString();

        JsonObject searchArgs = new JsonObject();
        searchArgs.addProperty("query", "末影龙");
        JsonObject found = new MemorySearchTool(store).invoke(searchArgs, new ToolContext(null, request("member-1")));
        assertEquals(1, found.get("returned").getAsInt());
        assertEquals(id, found.getAsJsonArray("entries").get(0).getAsJsonObject().get("id").getAsString());
        assertEquals(0, new MemorySearchTool(store).invoke(searchArgs,
                new ToolContext(null, request("member-2"))).get("returned").getAsInt());

        JsonObject forgetArgs = new JsonObject();
        forgetArgs.addProperty("id", id);
        assertThrows(IllegalArgumentException.class, () -> new MemoryForgetTool(store)
                .invoke(forgetArgs, new ToolContext(null, request("member-2"))));
        JsonObject deleted = new MemoryForgetTool(store).invoke(forgetArgs, new ToolContext(null, request("member-1")));
        assertTrue(deleted.get("deleted").getAsBoolean());
    }

    @Test
    void groupScopeRequiresAdminAndMemoryToolsRunOffTheServerThread() {
        MemoryStore store = new MemoryStore(dir, new QQAgentConfig.Memory());
        MemorySaveTool save = new MemorySaveTool(store);
        JsonObject args = new JsonObject();
        args.addProperty("text", "每周六活动");
        args.addProperty("scope", "group");
        assertThrows(IllegalArgumentException.class,
                () -> save.invoke(args, new ToolContext(null, request("member-1"))));
        JsonObject saved = save.invoke(args, new ToolContext(null, adminRequest()));
        assertEquals("group", saved.get("scope").getAsString());

        assertFalse(save.runsOnServerThread());
        assertFalse(new MemorySearchTool(store).runsOnServerThread());
        assertFalse(new MemoryForgetTool(store).runsOnServerThread());
    }
}
