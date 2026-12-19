package me.stellarletter.mcagent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.google.gson.JsonObject;

class KnowledgeToolsTest {
    @TempDir
    Path tempDir;

    private KnowledgeBaseStore store() throws Exception {
        Path kb = tempDir.resolve("mcagent/kb");
        Path commands = kb.resolve("mc-commands");
        Files.createDirectories(commands);
        Files.writeString(commands.resolve("base.json"),
                "{\"name\":\"我的世界游戏指令\",\"description\":\"指令\",\"role\":\"commands\"}",
                StandardCharsets.UTF_8);
        Files.writeString(commands.resolve("give.md"), """
                ---
                id: give
                title: /give
                summary: 给予物品
                command: give
                source: https://minecraft.wiki/w/Commands/give
                tags: 原版
                ---
                """ + "这是一段很长的正文，用于测试截断功能是否生效。".repeat(40), StandardCharsets.UTF_8);
        Path common = kb.resolve("mc-common");
        Files.createDirectories(common);
        Files.writeString(common.resolve("base.json"),
                "{\"name\":\"我的世界游戏知识常识\",\"description\":\"常识\",\"role\":\"general\"}",
                StandardCharsets.UTF_8);
        Files.writeString(common.resolve("redstone.md"), """
                ---
                id: redstone
                title: 红石基础
                summary: 红石信号和元件
                tags: 红石, 常识
                ---
                红石信号强度为 0 到 15。
                """, StandardCharsets.UTF_8);
        MCAgentConfig.Knowledge config = new MCAgentConfig.Knowledge();
        config.maxEntryChars = 500;
        return new KnowledgeBaseStore(tempDir, config);
    }

    @Test
    void listsBasesEntriesAndSearchHits() throws Exception {
        KnowledgeBaseStore store = store();
        KnowledgeListTool tool = new KnowledgeListTool(store);

        JsonObject bases = tool.invoke(new JsonObject(), new ToolContext(null, request()));
        assertEquals(2, bases.get("returned").getAsInt());
        assertEquals(2, bases.getAsJsonArray("bases").size());

        JsonObject args = new JsonObject();
        args.addProperty("kb", "mc-commands");
        JsonObject entries = tool.invoke(args, new ToolContext(null, request()));
        assertEquals(1, entries.get("total").getAsInt());
        assertEquals("give", entries.getAsJsonArray("entries").get(0).getAsJsonObject().get("id").getAsString());

        JsonObject query = new JsonObject();
        query.addProperty("query", "红石");
        JsonObject hits = tool.invoke(query, new ToolContext(null, request()));
        assertEquals(1, hits.get("returned").getAsInt());
        assertEquals("mc-common", hits.getAsJsonArray("entries").get(0).getAsJsonObject().get("kb").getAsString());

        JsonObject missing = new JsonObject();
        missing.addProperty("kb", "nope");
        assertThrows(IllegalArgumentException.class, () -> tool.invoke(missing, new ToolContext(null, request())));
        JsonObject missingSearch = new JsonObject();
        missingSearch.addProperty("kb", "nope");
        missingSearch.addProperty("query", "红石");
        assertThrows(IllegalArgumentException.class, () -> tool.invoke(missingSearch, new ToolContext(null, request())));
    }

    @Test
    void readsEntryMarksCommandReadAndTruncates() throws Exception {
        KnowledgeBaseStore store = store();
        KnowledgeReadTool read = new KnowledgeReadTool(store);
        AgentRequest request = request();
        assertFalse(request.knowledge().hasReadCommand("give"));

        JsonObject args = new JsonObject();
        args.addProperty("kb", "mc-commands");
        args.addProperty("id", "give");
        JsonObject data = read.invoke(args, new ToolContext(null, request));

        assertEquals("give", data.get("id").getAsString());
        assertEquals("https://minecraft.wiki/w/Commands/give", data.get("source").getAsString());
        assertTrue(data.get("truncated").getAsBoolean());
        assertTrue(data.get("content").getAsString().contains("[entry truncated]"));
        assertTrue(request.knowledge().hasReadCommand("give"));
        assertTrue(request.knowledge().hasReadEntry("mc-commands", "give"));

        JsonObject unknown = new JsonObject();
        unknown.addProperty("kb", "mc-commands");
        unknown.addProperty("id", "nope");
        assertThrows(IllegalArgumentException.class, () -> read.invoke(unknown, new ToolContext(null, request())));
        JsonObject missingKb = new JsonObject();
        missingKb.addProperty("kb", "nope");
        missingKb.addProperty("id", "give");
        assertThrows(IllegalArgumentException.class, () -> read.invoke(missingKb, new ToolContext(null, request())));
    }

    private static AgentRequest request() {
        return new AgentRequest("message-1", "group-1", "member-1", "小明", "test");
    }
}
