package me.stellarletter.qqagent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class QQAuthStoreTest {
    @TempDir
    Path tempDir;

    @Test
    void receiptApprovalPersistsAndIsScopedToGroupAndMember() throws Exception {
        long[] now = {1_000_000L};
        QQAuthStore store = QQAuthStore.load(tempDir, () -> now[0]);

        QQAuthStore.ReceiptRequest request = store.request("group-1", "member-1", "小明");
        assertFalse(request.alreadyAuthenticated());
        assertNotNull(request.receipt());
        assertEquals(8, request.receipt().length());
        assertEquals(QQAuthStore.RECEIPT_TTL_SECONDS, request.expiresInSeconds());
        assertNull(store.roleFor("group-1", "member-1"));

        QQAuthStore.Approval approval = store.approve(request.receipt().toLowerCase(), null);
        assertEquals(QQAuthRole.ADMIN, approval.role());
        assertEquals("小明", approval.nickname());
        assertEquals(QQAuthRole.ADMIN, store.roleFor("group-1", "member-1"));
        assertNull(store.roleFor("group-2", "member-1"));
        assertNull(store.roleFor("group-1", "member-2"));

        QQAuthStore reloaded = QQAuthStore.load(tempDir, () -> now[0]);
        assertEquals(QQAuthRole.ADMIN, reloaded.roleFor("group-1", "member-1"));
        assertThrows(IllegalArgumentException.class, () -> store.approve(request.receipt(), null));

        QQAuthStore.ReceiptRequest already = store.request("group-1", "member-1", "小明");
        assertTrue(already.alreadyAuthenticated());
        assertEquals(QQAuthRole.ADMIN, already.role());
        assertNull(already.receipt());
    }

    @Test
    void consoleCanOverrideRoleToOwner() throws Exception {
        QQAuthStore store = QQAuthStore.load(tempDir, () -> 1_000_000L);
        QQAuthStore.ReceiptRequest request = store.request("group-1", "member-1", "小明");

        QQAuthStore.Approval approval = store.approve(request.receipt(), QQAuthRole.OWNER);

        assertEquals(QQAuthRole.OWNER, approval.role());
        assertEquals(QQAuthRole.OWNER, store.roleFor("group-1", "member-1"));
    }

    @Test
    void newerRequestInvalidatesOlderReceiptAndExpiredReceiptsAreRejected() throws Exception {
        long[] now = {1_000_000L};
        QQAuthStore store = QQAuthStore.load(tempDir, () -> now[0]);

        QQAuthStore.ReceiptRequest older = store.request("group-1", "member-1", "小明");
        QQAuthStore.ReceiptRequest newer = store.request("group-1", "member-1", "小明");
        assertThrows(IllegalArgumentException.class, () -> store.approve(older.receipt(), null));
        assertNull(store.roleFor("group-1", "member-1"));

        now[0] += (QQAuthStore.RECEIPT_TTL_SECONDS + 1L) * 1000L;
        assertThrows(IllegalArgumentException.class, () -> store.approve(newer.receipt(), null));
    }

    @Test
    void unknownReceiptAndMissingIdentityAreRejected() throws Exception {
        QQAuthStore store = QQAuthStore.load(tempDir, () -> 1_000_000L);

        assertThrows(IllegalArgumentException.class, () -> store.approve("NOSUCHCODE", null));
        assertThrows(IllegalArgumentException.class, () -> store.request("", "member-1", "小明"));
        assertThrows(IllegalArgumentException.class, () -> store.request("group-1", "", "小明"));
    }
}
