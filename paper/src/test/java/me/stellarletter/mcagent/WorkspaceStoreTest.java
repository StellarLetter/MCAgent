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

class WorkspaceStoreTest {
    @TempDir
    Path tempDir;

    @Test
    void sharedWorkspaceIsReadableAndWritableByAnySession() throws Exception {
        WorkspaceStore store = store(null);
        AgentRequest guest = request(null, false);

        JsonObject written = store.write(guest, "shared", "docs/note.txt", "你好 world", false);
        assertTrue(written.get("created").getAsBoolean());
        assertTrue(Files.exists(store.sharedRoot().resolve("docs/note.txt")));
        assertEquals("你好 world", store.read(guest, "shared", "docs/note.txt").get("content").getAsString());

        JsonObject edited = store.edit(guest, "shared", "docs/note.txt", "world", "QQ", false);
        assertEquals(1, edited.get("replacements").getAsInt());
        assertEquals("你好 QQ", store.read(guest, "shared", "docs/note.txt").get("content").getAsString());

        JsonObject listed = store.list(guest, "shared", "docs");
        assertEquals(1, listed.getAsJsonArray("entries").size());
        assertEquals("note.txt", listed.getAsJsonArray("entries").get(0).getAsJsonObject()
                .get("name").getAsString());
    }

    @Test
    void overwritingAnExistingFileRequiresExplicitOverwrite() {
        WorkspaceStore store = store(null);
        AgentRequest guest = request(null, false);
        store.write(guest, "shared", "a.txt", "one", false);

        IllegalArgumentException exists = assertThrows(IllegalArgumentException.class,
                () -> store.write(guest, "shared", "a.txt", "two", false));
        assertTrue(exists.getMessage().contains("overwrite"));
        JsonObject replaced = store.write(guest, "shared", "a.txt", "two", true);
        assertFalse(replaced.get("created").getAsBoolean());
        assertEquals("two", store.read(guest, "shared", "a.txt").get("content").getAsString());
    }

    @Test
    void safeWorkspaceRequiresAuthenticatedOwnerOrAdmin() {
        WorkspaceStore store = store(null);
        AgentRequest guest = request(null, false);
        AgentRequest admin = request(QQAuthRole.ADMIN, false);
        AgentRequest owner = request(QQAuthRole.OWNER, false);

        IllegalArgumentException denied = assertThrows(IllegalArgumentException.class,
                () -> store.write(guest, "safe", "a.txt", "x", false));
        assertTrue(denied.getMessage().contains("安全"));
        assertThrows(IllegalArgumentException.class, () -> store.read(guest, "safe", "a.txt"));

        store.write(admin, "safe", "a.txt", "admin note", false);
        assertEquals("admin note", store.read(owner, "safe", "a.txt").get("content").getAsString());
        assertTrue(Files.exists(store.safeRoot().resolve("a.txt")));
    }

    @Test
    void anyScopeRequiresSudoAndStaysInsideTheServerDirectory() throws Exception {
        WorkspaceStore store = store(null);
        Files.writeString(tempDir.resolve("server/config/inside.txt"), "inside", StandardCharsets.UTF_8);
        Path outside = tempDir.resolve("outside.txt");
        Files.writeString(outside, "secret", StandardCharsets.UTF_8);

        AgentRequest admin = request(QQAuthRole.ADMIN, false);
        AgentRequest sudoOwner = request(QQAuthRole.OWNER, true);
        AgentRequest unauthenticatedSudo = request(null, true);

        assertThrows(IllegalArgumentException.class,
                () -> store.read(admin, "any", "config/inside.txt"));
        assertThrows(IllegalArgumentException.class,
                () -> store.read(unauthenticatedSudo, "any", "config/inside.txt"));

        assertEquals("inside", store.read(sudoOwner, "any", "config/inside.txt").get("content").getAsString());
        store.write(sudoOwner, "any", "mods/new.txt", "from sudo", false);
        assertTrue(Files.exists(tempDir.resolve("server/mods/new.txt")));
        store.write(sudoOwner, "any", tempDir.resolve("server/config/abs.txt").toString(), "abs", false);
        assertTrue(Files.exists(tempDir.resolve("server/config/abs.txt")));

        IllegalArgumentException outsideAbsolute = assertThrows(IllegalArgumentException.class,
                () -> store.read(sudoOwner, "any", outside.toString()));
        assertTrue(outsideAbsolute.getMessage().contains("服务器目录"));
        assertThrows(IllegalArgumentException.class,
                () -> store.read(sudoOwner, "any", "../outside.txt"));
        assertThrows(IllegalArgumentException.class,
                () -> store.write(sudoOwner, "any", "../outside.txt", "x", false));
    }

    @Test
    void deleteIsSudoOnlyAndHandlesDirectories() {
        WorkspaceStore store = store(null);
        AgentRequest guest = request(null, false);
        AgentRequest sudoAdmin = request(QQAuthRole.ADMIN, true);
        store.write(guest, "shared", "dir/a.txt", "a", false);
        store.write(guest, "shared", "dir/sub/b.txt", "b", false);

        IllegalArgumentException denied = assertThrows(IllegalArgumentException.class,
                () -> store.delete(request(QQAuthRole.ADMIN, false), "shared", "dir/a.txt", false));
        assertTrue(denied.getMessage().contains("sudo"));
        assertThrows(IllegalArgumentException.class,
                () -> store.delete(request(null, true), "shared", "dir/a.txt", false));

        JsonObject deletedFile = store.delete(sudoAdmin, "shared", "dir/a.txt", false);
        assertEquals("file", deletedFile.get("deleted").getAsString());
        assertFalse(Files.exists(store.sharedRoot().resolve("dir/a.txt")));

        IllegalArgumentException nonEmpty = assertThrows(IllegalArgumentException.class,
                () -> store.delete(sudoAdmin, "shared", "dir", false));
        assertTrue(nonEmpty.getMessage().contains("recursive"));
        JsonObject deletedDir = store.delete(sudoAdmin, "shared", "dir", true);
        assertEquals("directory", deletedDir.get("deleted").getAsString());
        assertFalse(Files.exists(store.sharedRoot().resolve("dir")));

        assertThrows(IllegalArgumentException.class, () -> store.delete(sudoAdmin, "shared", "", true));
        assertThrows(IllegalArgumentException.class, () -> store.delete(sudoAdmin, "any", "", true));
    }

    @Test
    void workspacePathsRejectTraversalAbsolutePathsAndBadNames() {
        WorkspaceStore store = store(null);
        AgentRequest guest = request(null, false);
        for (String bad : new String[]{"../evil.txt", "a/../../evil.txt", "/etc/passwd", "C:/Windows/win.ini",
                "a//b.txt", "./a.txt", "CON.txt", "bad:name.txt", "trailing. "}) {
            assertThrows(IllegalArgumentException.class,
                    () -> store.write(guest, "shared", bad, "x", true), bad);
        }
        assertThrows(IllegalArgumentException.class,
                () -> store.read(guest, "shared", "a" + '\0' + "b.txt"));
        assertThrows(IllegalArgumentException.class,
                () -> store.write(guest, "shared", "ok.txt", "nul" + '\0' + "here", true));
    }

    @Test
    void symlinksCannotEscapeTheWorkspace() throws Exception {
        WorkspaceStore store = store(null);
        AgentRequest guest = request(null, false);
        Path outsideDir = tempDir.resolve("outside-dir");
        Files.createDirectories(outsideDir);
        Files.writeString(outsideDir.resolve("secret.txt"), "secret", StandardCharsets.UTF_8);
        Path link = store.sharedRoot().resolve("escape");
        try {
            Files.createSymbolicLink(link, outsideDir);
        } catch (UnsupportedOperationException | java.io.IOException | SecurityException e) {
            return; // symlinks unavailable (e.g. unprivileged Windows)
        }

        assertThrows(IllegalArgumentException.class,
                () -> store.read(guest, "shared", "escape/secret.txt"));
        assertThrows(IllegalArgumentException.class,
                () -> store.write(guest, "shared", "escape/new.txt", "x", false));
        assertFalse(Files.exists(outsideDir.resolve("new.txt")));
    }

    @Test
    void sizeAndQuotaLimitsAreEnforced() throws Exception {
        MCAgentConfig.Workspace config = new MCAgentConfig.Workspace();
        config.maxReadBytes = 32;
        config.maxWriteBytes = 32;
        config.maxFiles = 2;
        config.maxTotalBytes = 50;
        WorkspaceStore store = store(config);
        AgentRequest guest = request(null, false);

        IllegalArgumentException tooLarge = assertThrows(IllegalArgumentException.class,
                () -> store.write(guest, "shared", "big.txt", "x".repeat(33), false));
        assertTrue(tooLarge.getMessage().contains("过大"));
        store.write(guest, "shared", "a.txt", "x".repeat(20), false);
        store.write(guest, "shared", "b.txt", "x".repeat(20), false);
        IllegalArgumentException tooMany = assertThrows(IllegalArgumentException.class,
                () -> store.write(guest, "shared", "c.txt", "x", false));
        assertTrue(tooMany.getMessage().contains("文件数"));
        IllegalArgumentException total = assertThrows(IllegalArgumentException.class,
                () -> store.write(guest, "shared", "a.txt", "x".repeat(32), true));
        assertTrue(total.getMessage().contains("总大小"));
        // Content written outside the tool is still checked when read.
        Files.writeString(store.sharedRoot().resolve("direct.txt"), "y".repeat(40), StandardCharsets.UTF_8);
        assertThrows(IllegalArgumentException.class, () -> store.read(guest, "shared", "direct.txt"));
    }

    @Test
    void binaryAndInvalidUtf8AreRejected() throws Exception {
        WorkspaceStore store = store(null);
        AgentRequest guest = request(null, false);
        Files.write(store.sharedRoot().resolve("bytes.bin"), new byte[]{0, 1, 2, 3});
        IllegalArgumentException nul = assertThrows(IllegalArgumentException.class,
                () -> store.read(guest, "shared", "bytes.bin"));
        assertTrue(nul.getMessage().contains("文本") || nul.getMessage().contains("NUL"));
        Files.write(store.sharedRoot().resolve("bad-utf8.txt"), new byte[]{(byte) 0xC3, 0x28});
        IllegalArgumentException utf8 = assertThrows(IllegalArgumentException.class,
                () -> store.read(guest, "shared", "bad-utf8.txt"));
        assertTrue(utf8.getMessage().contains("UTF-8"));
    }

    @Test
    void editRequiresUniqueMatchUnlessReplaceAll() {
        WorkspaceStore store = store(null);
        AgentRequest guest = request(null, false);
        store.write(guest, "shared", "dup.txt", "x x x", false);

        IllegalArgumentException ambiguous = assertThrows(IllegalArgumentException.class,
                () -> store.edit(guest, "shared", "dup.txt", "x", "y", false));
        assertTrue(ambiguous.getMessage().contains("多次"));
        JsonObject all = store.edit(guest, "shared", "dup.txt", "x", "y", true);
        assertEquals(3, all.get("replacements").getAsInt());
        assertEquals("y y y", store.read(guest, "shared", "dup.txt").get("content").getAsString());
        assertThrows(IllegalArgumentException.class,
                () -> store.edit(guest, "shared", "dup.txt", "missing", "z", true));
        assertThrows(IllegalArgumentException.class,
                () -> store.edit(guest, "shared", "dup.txt", "", "z", true));
    }

    @Test
    void statusReportsRootAndLimitsAndRootDirectoryIsCreated() throws Exception {
        WorkspaceStore store = store(null);
        assertTrue(Files.isDirectory(store.sharedRoot()));
        assertTrue(Files.isDirectory(store.safeRoot()));
        assertTrue(store.sharedRoot().startsWith(tempDir.resolve("server").toRealPath()));
        String status = store.statusText();
        assertTrue(status.contains("root=config/mcagent/workspace"));
        assertTrue(status.contains("quota=500files/2097152B"));
    }

    @Test
    void paperLayoutKeepsWorkspaceInsideThePluginDataFolder() throws Exception {
        Path serverDir = tempDir.resolve("server");
        Path dataDir = serverDir.resolve("plugins/MCAgent");
        Files.createDirectories(dataDir);
        MCAgentConfig.Workspace config = new MCAgentConfig.Workspace();
        config.rootDir = "workspace";
        WorkspaceStore store = new WorkspaceStore(dataDir, dataDir, serverDir, config);
        assertTrue(Files.isDirectory(dataDir.resolve("workspace/shared")));
        assertTrue(Files.isDirectory(dataDir.resolve("workspace/safe")));
        assertTrue(store.statusText().contains("root=plugins/MCAgent/workspace"));
    }

    private WorkspaceStore store(MCAgentConfig.Workspace config) {
        Path serverDir = tempDir.resolve("server");
        Path configDir = serverDir.resolve("config");
        try {
            Files.createDirectories(configDir);
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
        return new WorkspaceStore(configDir, configDir.resolve("mcagent"), serverDir,
                config == null ? new MCAgentConfig.Workspace() : config);
    }

    private static AgentRequest request(QQAuthRole role, boolean sudo) {
        return new AgentRequest("message-1", "group-1", "member-1", "小明", "test", role, sudo);
    }
}
