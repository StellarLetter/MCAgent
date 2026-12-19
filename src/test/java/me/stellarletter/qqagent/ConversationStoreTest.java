package me.stellarletter.qqagent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ConversationStoreTest {
    private static final ConversationStore.Key KEY = new ConversationStore.Key("group", "member-1");
    private static final ConversationStore.Key OTHER = new ConversationStore.Key("group", "member-2");

    @Test
    void keepsRecentMessagesAndIsolatesUsers() {
        ConversationStore store = new ConversationStore(true, 8, 600, 256);
        store.appendExchange(KEY, "你好", "我在。", 1000);
        store.appendExchange(OTHER, "别人", "别人的回复", 1000);

        assertEquals(2, store.recent(KEY, 1100).size());
        assertEquals("你好", store.recent(KEY, 1100).get(0).content());
        assertEquals("我在。", store.recent(KEY, 1100).get(1).content());
        assertEquals("别人", store.recent(OTHER, 1100).get(0).content());
    }

    @Test
    void ttlExpiresSession() {
        ConversationStore store = new ConversationStore(true, 8, 60, 256);
        store.appendExchange(KEY, "你好", "我在。", 1000);

        assertTrue(store.recent(KEY, 1000 + 61_000).isEmpty());
    }

    @Test
    void maxMessagesAndMaxSessionsAreBounded() {
        ConversationStore store = new ConversationStore(true, 4, 600, 2);
        store.appendExchange(KEY, "u1", "a1", 1000);
        store.appendExchange(KEY, "u2", "a2", 2000);
        store.appendExchange(KEY, "u3", "a3", 3000);
        assertEquals(4, store.recent(KEY, 3100).size());
        assertEquals("u2", store.recent(KEY, 3100).get(0).content());

        store.appendExchange(OTHER, "u4", "a4", 3000);
        ConversationStore.Key third = new ConversationStore.Key("group", "member-3");
        store.appendExchange(third, "u5", "a5", 3000);
        assertEquals(2, store.size());
    }

    @Test
    void persistedSessionsSurviveReloadAndRespectTtl(@TempDir Path dir) {
        Path file = dir.resolve(ConversationStore.FILE_NAME);
        long now = System.currentTimeMillis();
        ConversationStore store = new ConversationStore(true, 8, 86400, 256, file);
        store.appendExchange(KEY, "u1", "a1", now);
        assertTrue(store.persisted());

        ConversationStore reloaded = new ConversationStore(true, 8, 86400, 256, file);
        assertEquals(2, reloaded.recent(KEY, now + 1000).size());
        assertEquals("u1", reloaded.recent(KEY, now + 1000).get(0).content());

        ConversationStore shortTtl = new ConversationStore(true, 8, 60, 256, file);
        assertTrue(shortTtl.recent(KEY, now + 61_000).isEmpty());
    }
}
