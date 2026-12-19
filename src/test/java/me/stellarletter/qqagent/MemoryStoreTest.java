package me.stellarletter.qqagent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MemoryStoreTest {
    @TempDir
    Path dir;

    private static QQAgentConfig.Memory memoryConfig() {
        return new QQAgentConfig.Memory();
    }

    private static AgentRequest userRequest(String member) {
        return new AgentRequest("msg-1", "group-1", member, "nick", "hi");
    }

    private static AgentRequest adminRequest() {
        return new AgentRequest("msg-2", "group-1", "admin-1", "admin", "hi", QQAuthRole.ADMIN, false);
    }

    @Test
    void userMemoryIsIsolatedPersistedAndSearchable() {
        MemoryStore store = new MemoryStore(dir, memoryConfig());
        MemoryStore.SaveResult saved = store.save(userRequest("member-1"), "喜欢红石自动化",
                MemoryStore.Kind.PREFERENCE, 4, MemoryStore.Scope.USER, null);
        assertEquals("created", saved.action());
        assertNotNull(saved.id());
        assertEquals(1, store.search(userRequest("member-1"), "红石", null, 8).total());
        assertEquals(0, store.search(userRequest("member-2"), "红石", null, 8).total());

        MemoryStore reloaded = new MemoryStore(dir, memoryConfig());
        assertEquals(1, reloaded.size());
        MemoryStore.SaveResult duplicate = reloaded.save(userRequest("member-1"), "喜欢红石自动化",
                MemoryStore.Kind.PREFERENCE, 4, MemoryStore.Scope.USER, null);
        assertEquals("duplicate", duplicate.action());
        assertEquals(saved.id(), duplicate.id());
    }

    @Test
    void anyMemberCanWriteGroupMemoryAndTheWholeGroupCanReadIt() {
        MemoryStore store = new MemoryStore(dir, memoryConfig());
        MemoryStore.SaveResult saved = store.save(userRequest("member-1"), "每周六晚八点活动",
                MemoryStore.Kind.PLAN, 4, MemoryStore.Scope.GROUP, null);
        assertEquals("created", saved.action());
        assertEquals("group", saved.scope().id());
        assertEquals(1, store.search(userRequest("member-2"), "活动", null, 8).total());
        assertEquals(0, store.search(new AgentRequest("msg-3", "group-2", "member-2", "nick", "hi"),
                "活动", null, 8).total());

        QQAgentConfig.Memory disabled = memoryConfig();
        disabled.group.enabled = false;
        MemoryStore reopened = new MemoryStore(dir, disabled);
        assertEquals(0, reopened.search(userRequest("member-2"), "活动", null, 8).total());
        assertFalse(reopened.renderPromptBlock(userRequest("member-2"), null).contains("本群共享记忆"));

        // Model judgment, not admin auth: another member of the same group can update/delete it.
        MemoryStore.SaveResult updated = store.save(userRequest("member-2"), "每周日晚上活动",
                MemoryStore.Kind.PLAN, 4, null, saved.id());
        assertEquals("updated", updated.action());
        assertTrue(store.forget(userRequest("member-2"), saved.id()));
    }

    @Test
    void capacityEvictsLeastImportantEntryInsteadOfRefusingWrites() {
        QQAgentConfig.Memory config = memoryConfig();
        config.limits.maxEntriesPerUser = 2;
        MemoryStore store = new MemoryStore(dir, config);
        MemoryStore.SaveResult low = store.save(userRequest("member-1"), "不重要",
                MemoryStore.Kind.NOTE, 1, null, null);
        store.save(userRequest("member-1"), "重要", MemoryStore.Kind.FACT, 5, null, null);
        MemoryStore.SaveResult third = store.save(userRequest("member-1"), "新的",
                MemoryStore.Kind.FACT, 3, null, null);

        assertEquals("created", third.action());
        assertEquals(low.id(), third.evictedId());
        assertEquals(2, store.size());
        List<String> texts = store.entriesForUser("group-1", "member-1").stream()
                .map(MemoryStore.Entry::text).toList();
        assertTrue(texts.contains("重要"));
        assertTrue(texts.contains("新的"));
        assertFalse(texts.contains("不重要"));
    }

    @Test
    void duplicatesUpdateAndOwnershipAreEnforced() {
        MemoryStore store = new MemoryStore(dir, memoryConfig());
        MemoryStore.SaveResult first = store.save(userRequest("member-1"), "喜欢红石",
                MemoryStore.Kind.PREFERENCE, 4, null, null);
        MemoryStore.SaveResult duplicate = store.save(userRequest("member-1"), "喜欢红石",
                MemoryStore.Kind.PREFERENCE, 4, null, null);
        assertEquals("duplicate", duplicate.action());
        assertEquals(first.id(), duplicate.id());

        MemoryStore.SaveResult updated = store.save(userRequest("member-1"), "现在喜欢建筑",
                MemoryStore.Kind.PREFERENCE, 5, null, first.id());
        assertEquals("updated", updated.action());
        assertEquals(first.id(), updated.id());
        assertEquals(0, store.search(userRequest("member-1"), "红石", null, 8).total());
        assertEquals(1, store.search(userRequest("member-1"), "建筑", null, 8).total());

        assertThrows(IllegalArgumentException.class, () -> store.save(userRequest("member-2"),
                "改别人的记忆", MemoryStore.Kind.FACT, 3, null, first.id()));
        assertThrows(IllegalArgumentException.class, () -> store.forget(userRequest("member-2"), first.id()));
        assertTrue(store.forget(userRequest("member-1"), first.id()));
        assertEquals(0, store.size());
    }

    @Test
    void adminPurgeRemovesUserEntriesAndGroupEntriesAuthoredByTheIdentity() {
        MemoryStore store = new MemoryStore(dir, memoryConfig());
        store.save(adminRequest(), "管理员的个人事实", MemoryStore.Kind.FACT, 3,
                MemoryStore.Scope.USER, null);
        store.save(adminRequest(), "群约定", MemoryStore.Kind.PLAN, 3, MemoryStore.Scope.GROUP, null);
        store.save(userRequest("member-2"), "别人的事实", MemoryStore.Kind.FACT, 3, null, null);
        assertEquals(2, store.countForIdentity("group-1", "admin-1"));
        assertEquals(2, store.purge("group-1", "admin-1"));
        assertEquals(1, store.size());
        assertEquals(0, store.countForIdentity("group-1", "admin-1"));

        MemoryStore.SaveResult saved = store.save(userRequest("member-2"), "临时记忆", null, null, null, null);
        assertTrue(store.forgetById(saved.id()));
        assertFalse(store.forgetById(saved.id()));
    }

    @Test
    void promptBlockHasRulesCoreOrderGroupAndSummary() {
        MemoryStore store = new MemoryStore(dir, memoryConfig());
        store.save(userRequest("member-1"), "低重要度", MemoryStore.Kind.NOTE, 1, null, null);
        store.save(userRequest("member-1"), "高重要度", MemoryStore.Kind.PREFERENCE, 5, null, null);
        store.save(adminRequest(), "本群约定", MemoryStore.Kind.PLAN, 4, MemoryStore.Scope.GROUP, null);
        String block = store.renderPromptBlock(userRequest("member-1"), "之前聊过红石");
        assertTrue(block.contains("【记忆使用规则】"));
        assertTrue(block.contains("memory_save"));
        assertTrue(block.contains("高重要度"));
        assertTrue(block.indexOf("高重要度") < block.indexOf("低重要度"));
        assertTrue(block.contains("本群共享记忆"));
        assertTrue(block.contains("本群约定"));
        assertTrue(block.contains("此前会话摘要"));
        assertTrue(block.contains("之前聊过红石"));
    }

    @Test
    void textIsCleanedAndOverlongTextIsRejected() {
        MemoryStore store = new MemoryStore(dir, memoryConfig());
        assertThrows(IllegalArgumentException.class, () -> store.save(userRequest("member-1"),
                "a".repeat(501), MemoryStore.Kind.FACT, 3, null, null));
        MemoryStore.SaveResult saved = store.save(userRequest("member-1"), "第一行\n第二行\u0007",
                MemoryStore.Kind.NOTE, 3, null, null);
        assertEquals("第一行 第二行", saved.text());
    }

    @Test
    void autoSaveUsesUserScopeAndDeduplicates() {
        MemoryStore store = new MemoryStore(dir, memoryConfig());
        MemoryStore.SaveResult auto = store.saveAuto("group-1", "member-1", "msg-9",
                "自动提取的事实", MemoryStore.Kind.FACT, 3);
        assertEquals("created", auto.action());
        assertEquals(MemoryStore.Scope.USER, auto.scope());
        assertEquals("auto", store.entriesForUser("group-1", "member-1").get(0).source());
        assertEquals("duplicate", store.saveAuto("group-1", "member-1", "msg-10",
                "自动提取的事实", MemoryStore.Kind.FACT, 3).action());
    }

    @Test
    void corruptFileIsBackedUpAndStoreStartsEmpty() throws Exception {
        Files.createDirectories(dir);
        Files.writeString(dir.resolve(MemoryStore.FILE_NAME), "{not json", StandardCharsets.UTF_8);
        MemoryStore store = new MemoryStore(dir, memoryConfig());
        assertEquals(0, store.size());
        assertFalse(store.warnings().isEmpty());
        try (Stream<Path> files = Files.list(dir)) {
            assertTrue(files.anyMatch(path -> path.getFileName().toString()
                    .startsWith(MemoryStore.FILE_NAME + ".corrupt-")));
        }
    }

    @Test
    void missingDirectoryAndFileAreCreatedOnFirstSave() {
        Path nested = dir.resolve("nested").resolve("memory");
        MemoryStore store = new MemoryStore(nested, memoryConfig());
        assertEquals(0, store.size());
        store.save(userRequest("member-1"), "新事实", null, null, null, null);
        assertTrue(Files.exists(nested.resolve(MemoryStore.FILE_NAME)));
    }
}
