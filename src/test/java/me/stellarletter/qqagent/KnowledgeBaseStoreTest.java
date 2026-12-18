package me.stellarletter.qqagent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class KnowledgeBaseStoreTest {
    @TempDir
    Path tempDir;

    @Test
    void loadsBasesEntriesAndCommandAliases() throws Exception {
        Path kb = tempDir.resolve("qqagent/kb");
        writeBase(kb, "commands", "指令库", "commands");
        writeEntry(kb, "commands", "give.md", """
                ---
                id: give
                title: /give
                summary: 给予物品
                command: give
                aliases: gv, /give
                source: https://minecraft.wiki/w/Commands/give
                tags: 原版, 物品
                ---
                给予玩家物品。
                """);
        writeBase(kb, "general", "常识库", "general");
        writeEntry(kb, "general", "basics.md", """
                ---
                title: 基础常识
                ---
                # 标题
                这是正文。
                """);

        KnowledgeBaseStore store = new KnowledgeBaseStore(tempDir, new QQAgentConfig.Knowledge());

        assertEquals(2, store.bases().size());
        KnowledgeBaseStore.Base commands = store.base("commands");
        assertNotNull(commands);
        assertEquals(KnowledgeBaseStore.Role.COMMANDS, commands.role());
        KnowledgeBaseStore.Entry give = store.entry("commands", "give");
        assertNotNull(give);
        assertEquals("给予物品", give.summary());
        assertEquals(List.of("give", "gv"), give.commands());
        assertNotNull(store.commandMatch("give"));
        assertNotNull(store.commandMatch("gv"));
        assertEquals("give", store.commandMatch("gv").entryId());
        assertNull(store.commandMatch("missing"));

        KnowledgeBaseStore.Base general = store.base("general");
        assertNotNull(general);
        assertEquals("basics", general.entries().get(0).id());
        assertEquals("基础常识", general.entries().get(0).title());
        assertTrue(general.entries().get(0).body().contains("这是正文"));

        String catalog = store.promptCatalog();
        assertTrue(catalog.contains("commands"));
        assertTrue(catalog.contains("general"));
        assertTrue(catalog.contains("knowledge_read"));
        assertTrue(catalog.contains("指令库"));
    }

    @Test
    void reloadPicksUpEditedAndAddedEntries() throws Exception {
        Path kb = tempDir.resolve("qqagent/kb");
        writeBase(kb, "commands", "指令库", "commands");
        writeEntry(kb, "commands", "list.md", entry("list", "旧内容", "list"));
        KnowledgeBaseStore store = new KnowledgeBaseStore(tempDir, new QQAgentConfig.Knowledge());
        assertTrue(store.entry("commands", "list").body().contains("旧内容"));

        writeEntry(kb, "commands", "list.md", entry("list", "新内容", "list"));
        writeEntry(kb, "commands", "time.md", entry("time", "查询时间", "time"));
        KnowledgeBaseStore.ReloadReport report = store.reload();

        assertEquals(2, report.entries());
        assertTrue(store.entry("commands", "list").body().contains("新内容"));
        assertFalse(store.entry("commands", "list").body().contains("旧内容"));
        assertNotNull(store.entry("commands", "time"));
        assertNotNull(store.commandMatch("time"));
    }

    @Test
    void createsEmptyBaseAndRejectsInvalidDuplicateIds() throws Exception {
        KnowledgeBaseStore store = new KnowledgeBaseStore(tempDir, new QQAgentConfig.Knowledge());

        KnowledgeBaseStore.CreateResult created = store.createBase("newkb", "新知识库");
        assertTrue(created.ok());
        store.reload();
        assertNotNull(store.base("newkb"));
        assertEquals(0, store.base("newkb").entries().size());

        assertFalse(store.createBase("newkb", "重复").ok());
        assertFalse(store.createBase("Bad Id", "非法").ok());
        assertFalse(store.createBase("good", " ").ok());
    }

    @Test
    void seedsBundledDefaultsWhenKnowledgeDirectoryIsMissing() {
        KnowledgeBaseStore store = new KnowledgeBaseStore(tempDir, new QQAgentConfig.Knowledge());

        assertTrue(store.lastReport().seeded());
        assertNotNull(store.base("mc-common"));
        assertNotNull(store.base("mc-commands"));
        assertTrue(store.base("mc-common").entries().size() >= 10);
        assertTrue(store.base("mc-commands").entries().size() >= 200);
        assertNotNull(store.commandMatch("give"));
        assertNotNull(store.commandMatch("//set"));
        assertNotNull(store.commandMatch("qqagent"));
        assertNotNull(store.commandMatch("amp"));
        assertTrue(store.promptCatalog().contains("mc-commands"));
        assertTrue(store.lastReport().warnings().isEmpty(), () -> store.lastReport().warnings().toString());
    }

    @Test
    void malformedEntriesAndBasesAreSkippedWithWarnings() throws Exception {
        Path kb = tempDir.resolve("qqagent/kb");
        writeBase(kb, "commands", "指令库", "commands");
        writeEntry(kb, "commands", "good.md", entry("good", "好条目", "good"));
        writeEntry(kb, "commands", "empty.md", """
                ---
                id: empty
                ---
                   """);
        writeEntry(kb, "commands", "dup.md", entry("good", "重复", "other"));
        Files.createDirectories(kb.resolve("broken"));
        Files.writeString(kb.resolve("broken/base.json"), "{not json", StandardCharsets.UTF_8);

        KnowledgeBaseStore store = new KnowledgeBaseStore(tempDir, new QQAgentConfig.Knowledge());

        assertNotNull(store.entry("commands", "good"));
        assertNull(store.entry("commands", "empty"));
        assertEquals(1, store.base("commands").entries().size());
        assertNull(store.base("broken"));
        assertTrue(store.lastReport().warnings().size() >= 3);
    }

    private static String entry(String id, String body, String command) {
        return "---\nid: " + id + "\ntitle: /" + id + "\ncommand: " + command + "\n---\n" + body + "\n";
    }

    private static void writeBase(Path kb, String id, String name, String role) throws IOException {
        Path dir = kb.resolve(id);
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("base.json"),
                "{\"name\":\"" + name + "\",\"description\":\"测试库\",\"role\":\"" + role + "\"}",
                StandardCharsets.UTF_8);
    }

    private static void writeEntry(Path kb, String base, String file, String content) throws IOException {
        Path dir = kb.resolve(base);
        Files.createDirectories(dir);
        Files.writeString(dir.resolve(file), content, StandardCharsets.UTF_8);
    }
}
