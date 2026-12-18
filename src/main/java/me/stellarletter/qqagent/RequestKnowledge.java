package me.stellarletter.qqagent;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-request knowledge reading state. It is created for one QQ message and
 * discarded afterwards, so a command entry read in an earlier turn does not
 * authorize a later execution.
 */
public final class RequestKnowledge {
    private final Set<String> readEntries = ConcurrentHashMap.newKeySet();
    private final Set<String> readCommands = ConcurrentHashMap.newKeySet();

    void markRead(KnowledgeBaseStore.Entry entry) {
        if (entry == null) {
            return;
        }
        readEntries.add(key(entry.baseId(), entry.id()));
        for (String command : entry.commands()) {
            readCommands.add(command);
        }
    }

    public boolean hasReadEntry(String baseId, String entryId) {
        return readEntries.contains(key(baseId, entryId));
    }

    public boolean hasReadCommand(String commandKey) {
        return readCommands.contains(commandKey);
    }

    public Set<String> readEntries() {
        return Set.copyOf(readEntries);
    }

    public Set<String> readCommands() {
        return Set.copyOf(readCommands);
    }

    private static String key(String baseId, String entryId) {
        return baseId + "/" + entryId;
    }
}
