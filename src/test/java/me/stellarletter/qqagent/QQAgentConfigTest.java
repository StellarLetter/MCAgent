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
        assertEquals(12, memory.core.maxEntries);
        assertEquals(1200, memory.core.maxChars);
        assertEquals(6, memory.core.maxGroupEntries);
        assertEquals(600, memory.core.maxGroupChars);
        assertEquals(12, memory.search.maxResults);
        assertEquals(500, memory.limits.maxTextCodePoints);
        assertEquals(50, memory.limits.maxEntriesPerUser);
        assertEquals(100, memory.limits.maxEntriesPerGroup);
        assertEquals(10000, memory.limits.maxTotalEntries);
        assertTrue(memory.background.enabled);
        assertEquals(4, memory.background.everyMessages);
        assertTrue(memory.background.summarize);
        assertTrue(memory.background.extract);
        assertEquals(500, memory.background.maxSummaryChars);
        assertEquals(5, memory.background.maxCandidates);
        assertEquals(0, memory.background.dailyAddQuota);
    }

    @Test
    void agentStepAndToolCallLimitsAllowLargeValuesAndClampOutOfRange(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve(QQAgentConfig.FILE_NAME), """
                { "agent": { "maxSteps": 16, "maxToolCalls": 64 } }
                """, StandardCharsets.UTF_8);
        QQAgentConfig config = QQAgentConfig.load(dir);
        assertEquals(16, config.agent.maxSteps);
        assertEquals(64, config.agent.maxToolCalls);

        Files.writeString(dir.resolve(QQAgentConfig.FILE_NAME), """
                { "agent": { "maxSteps": 9999, "maxToolCalls": 99999 } }
                """, StandardCharsets.UTF_8);
        config = QQAgentConfig.load(dir);
        assertEquals(64, config.agent.maxSteps);
        assertEquals(512, config.agent.maxToolCalls);

        Files.writeString(dir.resolve(QQAgentConfig.FILE_NAME), """
                { "agent": { "maxSteps": 0, "maxToolCalls": -1 } }
                """, StandardCharsets.UTF_8);
        config = QQAgentConfig.load(dir);
        assertEquals(1, config.agent.maxSteps);
        assertEquals(1, config.agent.maxToolCalls);
    }

    @Test
    void workspaceDefaultsAndOutOfRangeValuesAreClamped(@TempDir Path dir) throws Exception {
        QQAgentConfig defaults = QQAgentConfig.load(dir);
        assertFalse(defaults.agent.tools.workspace);
        assertEquals("qqagent/workspace", defaults.agent.workspace.rootDir);
        assertEquals(16384, defaults.agent.workspace.maxReadBytes);
        assertEquals(16384, defaults.agent.workspace.maxWriteBytes);
        assertEquals(500, defaults.agent.workspace.maxFiles);
        assertEquals(2097152, defaults.agent.workspace.maxTotalBytes);

        Files.writeString(dir.resolve(QQAgentConfig.FILE_NAME), """
                {
                  "agent": {
                    "workspace": {
                      "rootDir": " ",
                      "maxReadBytes": 1,
                      "maxWriteBytes": 999999,
                      "maxFiles": 0,
                      "maxTotalBytes": 1
                    }
                  }
                }
                """, StandardCharsets.UTF_8);
        QQAgentConfig config = QQAgentConfig.load(dir);

        assertEquals("qqagent/workspace", config.agent.workspace.rootDir);
        assertEquals(256, config.agent.workspace.maxReadBytes);
        assertEquals(65536, config.agent.workspace.maxWriteBytes);
        assertEquals(1, config.agent.workspace.maxFiles);
        assertEquals(65536, config.agent.workspace.maxTotalBytes);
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
        assertEquals(50, config.agent.memory.core.maxEntries);
        assertEquals(200, config.agent.memory.core.maxChars);
        assertFalse(config.agent.memory.group.enabled);
        assertEquals(1, config.agent.memory.limits.maxEntriesPerUser);
        // total must stay at least the per-group cap (default 100)
        assertEquals(100, config.agent.memory.limits.maxTotalEntries);
        assertEquals(2, config.agent.memory.background.everyMessages);
        assertEquals(99, config.agent.memory.background.dailyAddQuota);
    }
}
