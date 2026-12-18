package me.stellarletter.qqagent;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Short, in-memory, per-(group, member) conversation history. Only the user's
 * text and the assistant's final text are retained; tool traffic is ephemeral.
 */
public final class ConversationStore {
    public record Key(String groupOpenId, String memberOpenId) {
    }

    public record Message(String role, String content) {
    }

    private static final class Session {
        long lastAccessMillis;
        final Deque<Message> messages = new ArrayDeque<>();
    }

    private final boolean enabled;
    private final int maxMessages;
    private final long ttlMillis;
    private final LinkedHashMap<Key, Session> sessions;

    public ConversationStore(boolean enabled, int maxMessages, int ttlSeconds, int maxSessions) {
        this.enabled = enabled;
        this.maxMessages = maxMessages;
        this.ttlMillis = ttlSeconds * 1000L;
        this.sessions = new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<Key, Session> eldest) {
                return size() > maxSessions;
            }
        };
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
    }

    public synchronized int size() {
        return sessions.size();
    }

    private boolean isExpired(Session session, long nowMillis) {
        return nowMillis - session.lastAccessMillis > ttlMillis;
    }
}
