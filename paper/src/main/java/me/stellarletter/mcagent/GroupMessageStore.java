package me.stellarletter.mcagent;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Rolling per-group log of full-group messages under
 * {@code group-messages/<group>.jsonl} in the MCAgent data directory (Fabric:
 * {@code config/mcagent/}, Paper: {@code plugins/MCAgent/}). Only the newest
 * {@code maxMessages} per group are kept in memory and on disk. All access
 * happens on the MCAgent-GroupMessages thread (or the command thread for
 * status), never on the Minecraft main thread.
 *
 * <p>The files contain QQ message text and OpenIDs; they are runtime data and
 * must not be committed or shared.</p>
 */
public final class GroupMessageStore {
    static final String DIR_NAME = "group-messages";
    private static final Logger LOGGER = LoggerFactory.getLogger("MCAgent");
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    /** One stored full-group message. */
    public record Entry(String id, String groupOpenId, String memberOpenId, String nickname,
                        String content, String timestamp, long receivedAt) {
        JsonObject toJson() {
            JsonObject object = new JsonObject();
            object.addProperty("id", id);
            object.addProperty("group_openid", groupOpenId);
            object.addProperty("member_openid", memberOpenId);
            object.addProperty("nickname", nickname);
            object.addProperty("content", content);
            object.addProperty("timestamp", timestamp);
            object.addProperty("received_at", receivedAt);
            return object;
        }

        String toLine() {
            return GSON.toJson(toJson()) + "\n";
        }

        static Entry fromLine(String line) {
            try {
                JsonObject object = JsonParser.parseString(line).getAsJsonObject();
                String id = GroupAtMessage.str(object, "id", "");
                String groupOpenId = GroupAtMessage.str(object, "group_openid", "");
                if (id.isBlank() || groupOpenId.isBlank()) {
                    return null;
                }
                long receivedAt = 0L;
                if (object.has("received_at") && !object.get("received_at").isJsonNull()) {
                    try {
                        receivedAt = object.get("received_at").getAsLong();
                    } catch (RuntimeException ignored) {
                        receivedAt = 0L;
                    }
                }
                return new Entry(id, groupOpenId,
                        GroupAtMessage.str(object, "member_openid", ""),
                        GroupAtMessage.str(object, "nickname", ""),
                        GroupAtMessage.str(object, "content", ""),
                        GroupAtMessage.str(object, "timestamp", ""), receivedAt);
            } catch (RuntimeException e) {
                return null;
            }
        }
    }

    private final Path directory;
    private final int maxMessages;
    private final Map<String, Deque<Entry>> groups = new HashMap<>();
    private final Map<String, Set<String>> messageIds = new HashMap<>();
    private volatile String lastError = "";

    public GroupMessageStore(Path dataDir, int maxMessages) {
        this(dataDir, maxMessages, DIR_NAME);
    }

    /** Same rolling store in another runtime-data directory (e.g. game chat). */
    public GroupMessageStore(Path dataDir, int maxMessages, String directoryName) {
        this.directory = dataDir.resolve(directoryName);
        this.maxMessages = Math.max(1, maxMessages);
        try {
            Files.createDirectories(directory);
        } catch (IOException e) {
            lastError = "cannot create " + directory + ": " + e.getMessage();
            LOGGER.warn("MCAgent cannot create group message directory {}: {}", directory, e.toString());
        }
    }

    /** Appends one message; returns false for duplicates or malformed input. */
    public synchronized boolean add(GroupAtMessage message, long nowMillis) {
        if (message == null || message.id().isBlank() || message.groupOpenId().isBlank()) {
            return false;
        }
        Deque<Entry> deque = loadGroup(message.groupOpenId());
        if (messageIds.get(message.groupOpenId()).contains(message.id())) {
            return false;
        }
        Entry entry = new Entry(message.id(), message.groupOpenId(), message.memberOpenId(),
                message.nickname(), message.displayText(),
                message.timestamp() == null ? "" : message.timestamp(), nowMillis);
        boolean rewrite = deque.size() >= maxMessages;
        deque.addLast(entry);
        messageIds.get(message.groupOpenId()).add(entry.id());
        while (deque.size() > maxMessages) {
            Entry removed = deque.removeFirst();
            messageIds.get(message.groupOpenId()).remove(removed.id());
        }
        persist(message.groupOpenId(), deque, rewrite ? deque : null);
        return true;
    }

    /** Newest {@code limit} messages of one group, oldest first. */
    public synchronized List<Entry> recent(String groupOpenId, int limit) {
        if (groupOpenId == null || groupOpenId.isBlank() || limit <= 0) {
            return List.of();
        }
        Deque<Entry> deque = loadGroup(groupOpenId);
        List<Entry> all = new ArrayList<>(deque);
        int from = Math.max(0, all.size() - limit);
        return List.copyOf(all.subList(from, all.size()));
    }

    /** Number of messages currently kept in memory for a group (loads the file if needed). */
    public synchronized int sizeOf(String groupOpenId) {
        if (groupOpenId == null || groupOpenId.isBlank()) {
            return 0;
        }
        return loadGroup(groupOpenId).size();
    }

    /** Groups that have a message file on disk. */
    public synchronized int storedGroups() {
        if (!Files.isDirectory(directory)) {
            return 0;
        }
        int count = 0;
        try (var files = Files.list(directory)) {
            count = (int) files.filter(path -> path.getFileName().toString().endsWith(".jsonl")).count();
        } catch (IOException e) {
            lastError = "cannot list " + directory + ": " + e.getMessage();
        }
        return count;
    }

    /** Messages currently stored on disk across all groups (counts file lines). */
    public synchronized int storedMessages() {
        if (!Files.isDirectory(directory)) {
            return 0;
        }
        int total = 0;
        try (var files = Files.list(directory)) {
            for (Path file : files.filter(path -> path.getFileName().toString().endsWith(".jsonl")).toList()) {
                try {
                    for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                        if (!line.isBlank()) {
                            total++;
                        }
                    }
                } catch (IOException e) {
                    lastError = "cannot read " + file + ": " + e.getMessage();
                }
            }
        } catch (IOException e) {
            lastError = "cannot list " + directory + ": " + e.getMessage();
        }
        return total;
    }

    public String lastError() {
        return lastError;
    }

    public Path directory() {
        return directory;
    }

    private Deque<Entry> loadGroup(String groupOpenId) {
        Deque<Entry> existing = groups.get(groupOpenId);
        if (existing != null) {
            return existing;
        }
        Deque<Entry> deque = new ArrayDeque<>();
        Set<String> ids = new HashSet<>();
        Path file = fileFor(groupOpenId);
        boolean changed = false;
        if (Files.isRegularFile(file)) {
            try {
                String raw = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
                int lines = 0;
                for (String line : raw.split("\\R")) {
                    if (line.isBlank()) {
                        continue;
                    }
                    lines++;
                    Entry entry = Entry.fromLine(line);
                    if (entry == null || !groupOpenId.equals(entry.groupOpenId())) {
                        changed = true;
                        continue;
                    }
                    if (!ids.add(entry.id())) {
                        changed = true;
                        continue;
                    }
                    deque.addLast(entry);
                }
                if (deque.size() > maxMessages) {
                    changed = true;
                    while (deque.size() > maxMessages) {
                        Entry removed = deque.removeFirst();
                        ids.remove(removed.id());
                    }
                }
                if (lines != deque.size()) {
                    changed = true;
                }
            } catch (IOException | RuntimeException e) {
                lastError = "cannot read " + file + ": " + e.getMessage();
                LOGGER.warn("MCAgent cannot read group message file {}; starting empty: {}",
                        file.getFileName(), e.toString());
                deque.clear();
                ids.clear();
                changed = true;
            }
        }
        groups.put(groupOpenId, deque);
        messageIds.put(groupOpenId, ids);
        if (changed && Files.isRegularFile(file)) {
            persist(groupOpenId, deque, deque);
        }
        return deque;
    }

    /**
     * Appends the newest entry, or atomically rewrites {@code trimmedTo} when the
     * window is full. A null {@code trimmedTo} means a plain append.
     */
    private void persist(String groupOpenId, Deque<Entry> deque, Deque<Entry> trimmedTo) {
        Path file = fileFor(groupOpenId);
        try {
            Files.createDirectories(directory);
            if (trimmedTo == null) {
                Entry last = deque.peekLast();
                if (last == null) {
                    return;
                }
                Files.writeString(file, last.toLine(), StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                return;
            }
            StringBuilder content = new StringBuilder();
            for (Entry entry : trimmedTo) {
                content.append(entry.toLine());
            }
            Path temp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temp, content.toString(), StandardCharsets.UTF_8);
            try {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            lastError = "cannot write " + file.getFileName() + ": " + e.getMessage();
            LOGGER.warn("MCAgent cannot write group message file {}: {}",
                    file.getFileName(), e.toString());
        }
    }

    Path fileFor(String groupOpenId) {
        return directory.resolve(fileName(groupOpenId));
    }

    /** OpenIDs normally match {@code [A-Za-z0-9_-]+}; anything else is hashed. */
    static String fileName(String groupOpenId) {
        String id = groupOpenId == null ? "" : groupOpenId;
        if (id.matches("[A-Za-z0-9_-]{1,128}")) {
            return id + ".jsonl";
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(id.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest).substring(0, 32) + ".jsonl";
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
