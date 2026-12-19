package me.stellarletter.qqagent;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

/**
 * Short, per-(group, member) conversation history. Only the user's text and
 * the assistant's final text are retained; tool traffic is ephemeral.
 *
 * <p>When a storage file is supplied (config {@code agent.memory.session.persist}),
 * the same sessions are also persisted so a restart or {@code /qqagent reload}
 * can continue the conversation; TTL and limits then apply across restarts.</p>
 */
public final class ConversationStore {
    public static final String FILE_NAME = "sessions.json";
    private static final Logger LOGGER = LoggerFactory.getLogger("QQAgent");
    private static final Gson GSON = new GsonBuilder()
            .setPrettyPrinting()
            .disableHtmlEscaping()
            .create();

    public record Key(String groupOpenId, String memberOpenId) {
    }

    public record Message(String role, String content) {
    }

    private static final class Session {
        long lastAccessMillis;
        final Deque<Message> messages = new ArrayDeque<>();
    }

    private static final class SessionFile {
        int version = 1;
        List<StoredSession> sessions = new ArrayList<>();
    }

    private static final class StoredSession {
        String groupOpenId;
        String memberOpenId;
        long lastAccessMillis;
        List<StoredMessage> messages = new ArrayList<>();
    }

    private static final class StoredMessage {
        String role;
        String content;
    }

    private final boolean enabled;
    private final int maxMessages;
    private final int maxSessions;
    private final long ttlMillis;
    private final LinkedHashMap<Key, Session> sessions;
    private final Path storageFile;
    private volatile String lastError = "";

    public ConversationStore(boolean enabled, int maxMessages, int ttlSeconds, int maxSessions) {
        this(enabled, maxMessages, ttlSeconds, maxSessions, null);
    }

    public ConversationStore(boolean enabled, int maxMessages, int ttlSeconds, int maxSessions,
                             Path storageFile) {
        this.enabled = enabled;
        this.maxMessages = maxMessages;
        this.maxSessions = maxSessions;
        this.ttlMillis = ttlSeconds * 1000L;
        this.storageFile = storageFile;
        this.sessions = new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<Key, Session> eldest) {
                return size() > maxSessions;
            }
        };
        if (enabled && storageFile != null) {
            loadIfExists();
        }
    }

    /** Whether sessions are being written to disk. */
    public boolean persisted() {
        return enabled && storageFile != null;
    }

    public String lastError() {
        return lastError;
    }

    /** Returns old-to-new messages, excluding expired sessions. */
    public synchronized List<Message> recent(Key key, long nowMillis) {
        if (!enabled) {
            return List.of();
        }
        Session session = sessions.get(key);
        if (session == null) {
            return List.of();
        }
        if (isExpired(session, nowMillis)) {
            sessions.remove(key);
            return List.of();
        }
        session.lastAccessMillis = nowMillis;
        return List.copyOf(session.messages);
    }

    public synchronized void appendExchange(Key key, String user, String assistant, long nowMillis) {
        if (!enabled) {
            return;
        }
        Session session = sessions.get(key);
        if (session == null) {
            session = new Session();
            sessions.put(key, session);
        } else if (isExpired(session, nowMillis)) {
            session.messages.clear();
        }
        session.lastAccessMillis = nowMillis;
        session.messages.addLast(new Message("user", user));
        session.messages.addLast(new Message("assistant", assistant));
        while (session.messages.size() > maxMessages) {
            session.messages.removeFirst();
        }
        saveQuietly();
    }

    /** Clears in-memory and (when persisted) on-disk sessions. */
    public synchronized void clearSessions() {
        sessions.clear();
        saveQuietly();
    }

    public synchronized int size() {
        return sessions.size();
    }

    private boolean isExpired(Session session, long nowMillis) {
        return nowMillis - session.lastAccessMillis > ttlMillis;
    }

    private void loadIfExists() {
        try {
            if (!Files.exists(storageFile)) {
                return;
            }
            String json = Files.readString(storageFile, StandardCharsets.UTF_8);
            SessionFile data;
            try {
                data = GSON.fromJson(json, SessionFile.class);
            } catch (RuntimeException e) {
                throw new IOException("cannot parse " + storageFile + ": " + e.getMessage(), e);
            }
            if (data == null || data.version != 1) {
                throw new IOException("unsupported sessions file: " + storageFile);
            }
            long now = System.currentTimeMillis();
            if (data.sessions != null) {
                for (StoredSession stored : data.sessions) {
                    if (stored == null || stored.groupOpenId == null || stored.groupOpenId.isBlank()
                            || stored.memberOpenId == null || stored.memberOpenId.isBlank()) {
                        continue;
                    }
                    Key key = new Key(stored.groupOpenId, stored.memberOpenId);
                    if (sessions.containsKey(key) || now - stored.lastAccessMillis > ttlMillis) {
                        continue;
                    }
                    Session session = new Session();
                    session.lastAccessMillis = stored.lastAccessMillis;
                    if (stored.messages != null) {
                        for (StoredMessage message : stored.messages) {
                            if (message == null || message.content == null
                                    || !("user".equals(message.role) || "assistant".equals(message.role))) {
                                continue;
                            }
                            session.messages.addLast(new Message(message.role, message.content));
                        }
                    }
                    while (session.messages.size() > maxMessages) {
                        session.messages.removeFirst();
                    }
                    if (!session.messages.isEmpty()) {
                        sessions.put(key, session);
                    }
                }
            }
            trimSessions();
        } catch (Exception e) {
            lastError = e.toString();
            LOGGER.warn("QQAgent cannot load memory sessions; starting without them: {}", e.toString());
            backupCorrupt();
            sessions.clear();
        }
    }

    private void trimSessions() {
        // LinkedHashMap access order does not reflect loaded lastAccess values; drop oldest explicitly.
        while (sessions.size() > maxSessions) {
            Key oldestKey = null;
            long oldest = Long.MAX_VALUE;
            for (Map.Entry<Key, Session> entry : sessions.entrySet()) {
                if (entry.getValue().lastAccessMillis < oldest) {
                    oldest = entry.getValue().lastAccessMillis;
                    oldestKey = entry.getKey();
                }
            }
            if (oldestKey == null) {
                break;
            }
            sessions.remove(oldestKey);
        }
    }

    private void saveQuietly() {
        if (!persisted()) {
            return;
        }
        try {
            saveFile();
            lastError = "";
        } catch (Exception e) {
            lastError = e.toString();
            LOGGER.warn("QQAgent cannot save memory sessions: {}", e.toString());
        }
    }

    private void saveFile() throws IOException {
        Files.createDirectories(storageFile.getParent());
        SessionFile data = new SessionFile();
        for (Map.Entry<Key, Session> entry : sessions.entrySet()) {
            Key key = entry.getKey();
            Session session = entry.getValue();
            StoredSession stored = new StoredSession();
            stored.groupOpenId = key.groupOpenId();
            stored.memberOpenId = key.memberOpenId();
            stored.lastAccessMillis = session.lastAccessMillis;
            for (Message message : session.messages) {
                StoredMessage item = new StoredMessage();
                item.role = message.role();
                item.content = message.content();
                stored.messages.add(item);
            }
            data.sessions.add(stored);
        }
        Path temp = storageFile.resolveSibling(storageFile.getFileName() + ".tmp");
        Files.writeString(temp, GSON.toJson(data), StandardCharsets.UTF_8);
        try {
            Files.move(temp, storageFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temp, storageFile, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private void backupCorrupt() {
        if (storageFile == null || !Files.exists(storageFile)) {
            return;
        }
        try {
            Files.move(storageFile, storageFile.resolveSibling(
                            storageFile.getFileName() + ".corrupt-" + System.currentTimeMillis()),
                    StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            LOGGER.warn("QQAgent cannot back up corrupt sessions file {}: {}", storageFile, e.toString());
        }
    }
}
