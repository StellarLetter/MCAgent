package me.stellarletter.mcagent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GroupMessageStoreTest {
    @Test
    void keepsOnlyNewestMessagesPerGroupAndSurvivesReload(@TempDir Path dir) throws Exception {
        GroupMessageStore store = new GroupMessageStore(dir, 2);

        assertTrue(store.add(message("m1", "g1", "一"), 1000));
        assertTrue(store.add(message("m2", "g1", "二"), 2000));
        assertTrue(store.add(message("m3", "g1", "三"), 3000));
        assertFalse(store.add(message("m3", "g1", "三"), 4000)); // duplicate id
        assertTrue(store.add(message("g2-1", "g2", "别群"), 3000));

        List<GroupMessageStore.Entry> recent = store.recent("g1", 10);
        assertEquals(List.of("m2", "m3"), recent.stream().map(GroupMessageStore.Entry::id).toList());
        assertEquals("三", recent.get(1).content());
        assertEquals("2026-12-20T00:00:00+08:00", recent.get(1).timestamp());
        assertEquals(2, store.sizeOf("g1"));
        assertEquals(2, store.storedGroups());
        assertEquals(3, store.storedMessages());

        Path file = dir.resolve("mcagent").resolve("group-messages").resolve("g1.jsonl");
        List<String> lines = Files.readAllLines(file);
        assertEquals(2, lines.size());
        assertTrue(lines.get(0).contains("\"m2\""));

        GroupMessageStore reloaded = new GroupMessageStore(dir, 2);
        assertEquals(List.of("m2", "m3"),
                reloaded.recent("g1", 10).stream().map(GroupMessageStore.Entry::id).toList());
    }

    @Test
    void malformedLinesAreSkippedAndUnsafeGroupIdsAreHashed(@TempDir Path dir) throws Exception {
        GroupMessageStore store = new GroupMessageStore(dir, 10);
        Path file = store.fileFor("bad/group");
        assertTrue(file.getFileName().toString().matches("[0-9a-f]{32}\\.jsonl"));
        Files.createDirectories(file.getParent());
        Files.writeString(file,
                "not json\n{\"id\":\"ok\",\"group_openid\":\"bad/group\",\"content\":\"hi\"}\n");

        GroupMessageStore reloaded = new GroupMessageStore(dir, 10);
        List<GroupMessageStore.Entry> recent = reloaded.recent("bad/group", 10);
        assertEquals(1, recent.size());
        assertEquals("ok", recent.get(0).id());
        assertEquals("hi", recent.get(0).content());
    }

    private static GroupAtMessage message(String id, String group, String content) {
        return new GroupAtMessage(id, group, "member-" + id, "群友", content, "2026-12-20T00:00:00+08:00");
    }
}
