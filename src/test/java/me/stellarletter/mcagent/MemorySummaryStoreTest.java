package me.stellarletter.mcagent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MemorySummaryStoreTest {
    private static final ConversationStore.Key KEY = new ConversationStore.Key("group-1", "member-1");
    @TempDir
    Path dir;

    @Test
    void summaryIsTruncatedPersistedAndExpires() {
        MemorySummaryStore store = new MemorySummaryStore(dir, 10, 60, 4);
        long now = System.currentTimeMillis();
        store.put(KEY, "123456789012345", now);
        assertEquals("1234567890", store.textFor(KEY, now + 1000));

        MemorySummaryStore reloaded = new MemorySummaryStore(dir, 10, 3600, 4);
        assertEquals("1234567890", reloaded.textFor(KEY, now + 2000));

        assertNull(store.textFor(KEY, now + 61_000));
    }

    @Test
    void maxEntriesAndClearAreAppliedAndPersisted() {
        MemorySummaryStore store = new MemorySummaryStore(dir, 100, 3600, 2);
        long now = System.currentTimeMillis();
        store.put(new ConversationStore.Key("g", "m1"), "s1", now);
        store.put(new ConversationStore.Key("g", "m2"), "s2", now + 1);
        store.put(new ConversationStore.Key("g", "m3"), "s3", now + 2);
        assertEquals(2, store.size());

        store.clear();
        assertEquals(0, store.size());
        assertEquals(0, new MemorySummaryStore(dir, 100, 3600, 2).size());
    }
}
