package me.stellarletter.qqagent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class QQAgentConfigTest {
    @Test
    void reasoningEffortIsTrimmedLowercasedAndWhitelisted() {
        assertEquals("low", QQAgentConfig.normalizeReasoningEffort(" LOW "));
        assertEquals("medium", QQAgentConfig.normalizeReasoningEffort("medium"));
        assertEquals("", QQAgentConfig.normalizeReasoningEffort("ultra-plus"));
        assertEquals("", QQAgentConfig.normalizeReasoningEffort(null));
        assertEquals("", QQAgentConfig.normalizeReasoningEffort(""));
    }

    @Test
    void newLlmFieldsHaveExpectedDefaults() {
        QQAgentConfig.Llm llm = new QQAgentConfig.Llm();

        assertEquals(2048, llm.maxOutputTokens);
        assertEquals(false, llm.disableThinking);
        assertEquals("", llm.reasoningEffort);
    }

    @Test
    void memoryDefaultsMatchTheDesign() {
        QQAgentConfig.Memory memory = new QQAgentConfig.Memory();

        assertTrue(memory.enabled);
        assertTrue(memory.group.enabled);
        assertTrue(memory.session.persist);
        assertEquals(86400, memory.session.ttlSeconds);
        assertEquals(8, memory.core.maxEntries);
        assertEquals(800, memory.core.maxChars);
        assertEquals(4, memory.core.maxGroupEntries);
        assertEquals(8, memory.search.maxResults);
        assertEquals(200, memory.limits.maxTextCodePoints);
        assertEquals(20, memory.limits.maxEntriesPerUser);
        assertEquals(30, memory.limits.maxEntriesPerGroup);
        assertEquals(2000, memory.limits.maxTotalEntries);
        assertTrue(memory.background.enabled);
        assertEquals(4, memory.background.everyMessages);
        assertTrue(memory.background.summarize);
        assertTrue(memory.background.extract);
        assertEquals(300, memory.background.maxSummaryChars);
        assertEquals(3, memory.background.maxCandidates);
        assertEquals(5, memory.background.dailyAddQuota);
    }

    @Test
    void missingMemorySectionUsesDefaultsAndOutOfRangeValuesAreClamped(@TempDir Path dir) throws Exception {
        QQAgentConfig defaults = QQAgentConfig.load(dir);
        assertTrue(defaults.agent.memory.enabled);
        assertTrue(defaults.agent.memory.group.enabled);

        Files.writeString(dir.resolve(QQAgentConfig.FILE_NAME), """
                {
                  "agent": {
                    "memory": {
                      "core": { "maxEntries": 999, "maxChars": 1 },
                      "limits": { "maxEntriesPerUser": 0, "maxTotalEntries": 10 },
                      "group": { "enabled": false },
                      "background": { "everyMessages": 1, "dailyAddQuota": 99 }
                    }
                  }
                }
                """, StandardCharsets.UTF_8);
        QQAgentConfig config = QQAgentConfig.load(dir);

        assertTrue(config.agent.memory.enabled);
        assertEquals(20, config.agent.memory.core.maxEntries);
        assertEquals(200, config.agent.memory.core.maxChars);
        assertFalse(config.agent.memory.group.enabled);
        assertEquals(1, config.agent.memory.limits.maxEntriesPerUser);
        // total must stay at least the per-group cap (default 30)
        assertEquals(30, config.agent.memory.limits.maxTotalEntries);
        assertEquals(2, config.agent.memory.background.everyMessages);
        assertEquals(20, config.agent.memory.background.dailyAddQuota);
    }
}
