package me.stellarletter.mcagent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class QQBindStoreTest {
    @TempDir
    Path tempDir;

    private static final UUID PLAYER_A = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID PLAYER_B = UUID.fromString("00000000-0000-0000-0000-00000000000b");

    @Test
    void oneQQCanBindSeveralPlayersAndBindingsPersist() throws Exception {
        long[] now = {1_000_000L};
        QQBindStore store = QQBindStore.load(tempDir, () -> now[0]);

        QQBindStore.ReceiptRequest first = store.request("group-1", "member-1", "小明");
        assertEquals(8, first.receipt().length());
        assertEquals(QQBindStore.RECEIPT_TTL_SECONDS, first.expiresInSeconds());
        assertTrue(store.bindingsFor("group-1", "member-1").isEmpty());

        QQBindStore.Approval a = store.bind(first.receipt().toLowerCase(), PLAYER_A, "Steve");
        assertFalse(a.replaced());
        assertEquals("Steve", a.playerName());
        assertEquals(PLAYER_A, a.playerUuid());
        assertThrows(IllegalArgumentException.class, () -> store.bind(first.receipt(), PLAYER_B, "Alex"));

        QQBindStore.ReceiptRequest second = store.request("group-1", "member-1", "小明");
        QQBindStore.Approval b = store.bind(second.receipt(), PLAYER_B, "Alex");
        assertFalse(b.replaced());
        assertEquals(2, store.count());
        assertEquals(2, store.bindingsFor("group-1", "member-1").size());
        assertTrue(store.bindingsFor("group-1", "member-1").stream()
                .anyMatch(binding -> binding.playerName().equals("Steve")));
        assertTrue(store.bindingsFor("group-2", "member-1").isEmpty());

        QQBindStore reloaded = QQBindStore.load(tempDir, () -> now[0]);
        assertEquals(2, reloaded.count());
        assertEquals(2, reloaded.bindingsFor("group-1", "member-1").size());
    }

    @Test
    void reverseLookupFindsBindingsByPlayerName() throws Exception {
        QQBindStore store = QQBindStore.load(tempDir, () -> 1_000_000L);
        QQBindStore.ReceiptRequest request = store.request("group-1", "member-1", "小明");
        store.bind(request.receipt(), PLAYER_A, "Steve");

        assertEquals(1, store.bindingsForPlayer("steve").size());
        assertEquals("member-1", store.bindingsForPlayer("Steve").get(0).memberOpenId());
        assertEquals("group-1", store.bindingForPlayer(PLAYER_A).groupOpenId());
        assertEquals("member-1", store.bindingForPlayer(PLAYER_A).memberOpenId());
        assertNull(store.bindingForPlayer(PLAYER_B));
        assertTrue(store.bindingsForPlayer("Alex").isEmpty());
    }

    @Test
    void playerCanOnlyBeBoundToOneQQIdentity() throws Exception {
        QQBindStore store = QQBindStore.load(tempDir, () -> 1_000_000L);
        QQBindStore.ReceiptRequest first = store.request("group-1", "member-1", "小明");
        store.bind(first.receipt(), PLAYER_A, "Steve");

        QQBindStore.ReceiptRequest second = store.request("group-1", "member-2", "小红");
        QQBindStore.Approval approval = store.bind(second.receipt(), PLAYER_A, "SteveRenamed");

        assertTrue(approval.replaced());
        assertEquals("小红", approval.nickname());
        assertEquals("SteveRenamed", approval.playerName());
        assertEquals(1, store.count());
        assertTrue(store.bindingsFor("group-1", "member-1").isEmpty());
        assertEquals(1, store.bindingsFor("group-1", "member-2").size());
    }

    @Test
    void rebindingSamePlayerToSameQQUpdatesName() throws Exception {
        QQBindStore store = QQBindStore.load(tempDir, () -> 1_000_000L);
        QQBindStore.ReceiptRequest first = store.request("group-1", "member-1", "小明");
        store.bind(first.receipt(), PLAYER_A, "Steve");

        QQBindStore.ReceiptRequest second = store.request("group-1", "member-1", "小明");
        QQBindStore.Approval approval = store.bind(second.receipt(), PLAYER_A, "Steve2");

        assertTrue(approval.replaced());
        assertEquals(1, store.count());
        assertEquals("Steve2", store.bindingsFor("group-1", "member-1").get(0).playerName());
    }

    @Test
    void newerRequestInvalidatesOlderReceiptAndExpiredReceiptsAreRejected() throws Exception {
        long[] now = {1_000_000L};
        QQBindStore store = QQBindStore.load(tempDir, () -> now[0]);

        QQBindStore.ReceiptRequest older = store.request("group-1", "member-1", "小明");
        QQBindStore.ReceiptRequest newer = store.request("group-1", "member-1", "小明");
        assertThrows(IllegalArgumentException.class, () -> store.bind(older.receipt(), PLAYER_A, "Steve"));
        assertEquals(0, store.count());

        now[0] += (QQBindStore.RECEIPT_TTL_SECONDS + 1L) * 1000L;
        assertThrows(IllegalArgumentException.class, () -> store.bind(newer.receipt(), PLAYER_A, "Steve"));
    }

    @Test
    void unknownReceiptAndMissingIdentityAreRejected() throws Exception {
        QQBindStore store = QQBindStore.load(tempDir, () -> 1_000_000L);

        assertThrows(IllegalArgumentException.class, () -> store.bind("NOSUCHCODE", PLAYER_A, "Steve"));
        assertThrows(IllegalArgumentException.class, () -> store.request("", "member-1", "小明"));
        assertThrows(IllegalArgumentException.class, () -> store.request("group-1", "", "小明"));
        QQBindStore.ReceiptRequest request = store.request("group-1", "member-1", "小明");
        assertThrows(IllegalArgumentException.class, () -> store.bind(request.receipt(), null, "Steve"));
        assertThrows(IllegalArgumentException.class, () -> store.bind(request.receipt(), PLAYER_A, " "));
    }

    @Test
    void duplicatePlayerInFileIsRejected() throws Exception {
        Path file = tempDir.resolve("mcagent/bindings.json");
        Files.createDirectories(file.getParent());
        Files.writeString(file, """
                {"version":1,"bindings":[
                  {"groupOpenId":"group-1","memberOpenId":"member-1","nickname":"a",
                   "playerUuid":"00000000-0000-0000-0000-00000000000a","playerName":"Steve","boundAtMillis":1},
                  {"groupOpenId":"group-1","memberOpenId":"member-2","nickname":"b",
                   "playerUuid":"00000000-0000-0000-0000-00000000000a","playerName":"Alex","boundAtMillis":2}
                ]}
                """, StandardCharsets.UTF_8);

        assertThrows(java.io.IOException.class, () -> QQBindStore.load(tempDir));
    }
}
