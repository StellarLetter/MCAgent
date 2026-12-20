package me.stellarletter.mcagent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MCAgentConfigTest {
    @Test
    void reasoningEffortIsTrimmedLowercasedAndWhitelisted() {
        assertEquals("low", MCAgentConfig.normalizeReasoningEffort(" LOW "));
        assertEquals("medium", MCAgentConfig.normalizeReasoningEffort("medium"));
        assertEquals("", MCAgentConfig.normalizeReasoningEffort("ultra-plus"));
        assertEquals("", MCAgentConfig.normalizeReasoningEffort(null));
        assertEquals("", MCAgentConfig.normalizeReasoningEffort(""));
    }

    @Test
    void newLlmFieldsHaveExpectedDefaults() {
        MCAgentConfig.Llm llm = new MCAgentConfig.Llm();

        assertEquals(2048, llm.maxOutputTokens);
        assertEquals(false, llm.disableThinking);
        assertEquals("", llm.reasoningEffort);
    }

    @Test
    void memoryDefaultsMatchTheDesign() {
        MCAgentConfig.Memory memory = new MCAgentConfig.Memory();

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
        Files.writeString(dir.resolve(MCAgentConfig.FILE_NAME), """
                { "agent": { "maxSteps": 16, "maxToolCalls": 64 } }
                """, StandardCharsets.UTF_8);
        MCAgentConfig config = MCAgentConfig.load(dir);
        assertEquals(16, config.agent.maxSteps);
        assertEquals(64, config.agent.maxToolCalls);

        Files.writeString(dir.resolve(MCAgentConfig.FILE_NAME), """
                { "agent": { "maxSteps": 9999, "maxToolCalls": 99999 } }
                """, StandardCharsets.UTF_8);
        config = MCAgentConfig.load(dir);
        assertEquals(64, config.agent.maxSteps);
        assertEquals(512, config.agent.maxToolCalls);

        Files.writeString(dir.resolve(MCAgentConfig.FILE_NAME), """
                { "agent": { "maxSteps": 0, "maxToolCalls": -1 } }
                """, StandardCharsets.UTF_8);
        config = MCAgentConfig.load(dir);
        assertEquals(1, config.agent.maxSteps);
        assertEquals(1, config.agent.maxToolCalls);
    }

    @Test
    void workspaceDefaultsAndOutOfRangeValuesAreClamped(@TempDir Path dir) throws Exception {
        MCAgentConfig defaults = MCAgentConfig.load(dir);
        assertFalse(defaults.agent.tools.workspace);
        assertEquals("mcagent/workspace", defaults.agent.workspace.rootDir);
        assertEquals(16384, defaults.agent.workspace.maxReadBytes);
        assertEquals(16384, defaults.agent.workspace.maxWriteBytes);
        assertEquals(500, defaults.agent.workspace.maxFiles);
        assertEquals(2097152, defaults.agent.workspace.maxTotalBytes);

        Files.writeString(dir.resolve(MCAgentConfig.FILE_NAME), """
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
        MCAgentConfig config = MCAgentConfig.load(dir);

        assertEquals("mcagent/workspace", config.agent.workspace.rootDir);
        assertEquals(256, config.agent.workspace.maxReadBytes);
        assertEquals(65536, config.agent.workspace.maxWriteBytes);
        assertEquals(1, config.agent.workspace.maxFiles);
        assertEquals(65536, config.agent.workspace.maxTotalBytes);
    }

    @Test
    void missingMemorySectionUsesDefaultsAndOutOfRangeValuesAreClamped(@TempDir Path dir) throws Exception {
        MCAgentConfig defaults = MCAgentConfig.load(dir);
        assertTrue(defaults.agent.memory.enabled);
        assertTrue(defaults.agent.memory.group.enabled);

        Files.writeString(dir.resolve(MCAgentConfig.FILE_NAME), """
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
        MCAgentConfig config = MCAgentConfig.load(dir);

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

    @Test
    void attachmentDefaultsAndOutOfRangeValuesAreClamped(@TempDir Path dir) throws Exception {
        MCAgentConfig defaults = MCAgentConfig.load(dir);
        assertTrue(defaults.agent.attachments.enabled);
        assertTrue(defaults.agent.attachments.imageInput);
        assertEquals(4, defaults.agent.attachments.maxPerMessage);
        assertEquals(10485760, defaults.agent.attachments.maxImageBytes);
        assertEquals(20971520, defaults.agent.attachments.maxVideoBytes);
        assertEquals(262144, defaults.agent.attachments.maxFileBytes);
        assertEquals(6000, defaults.agent.attachments.maxFileTextChars);
        assertEquals(10, defaults.agent.attachments.downloadTimeoutSeconds);
        assertEquals(java.util.List.of("multimedia.nt.qq.com.cn"),
                defaults.agent.attachments.allowedHosts);

        Files.writeString(dir.resolve(MCAgentConfig.FILE_NAME), """
                {
                  "agent": {
                    "attachments": {
                      "maxPerMessage": 0,
                      "maxImageBytes": 1,
                      "maxVideoBytes": 999999999,
                      "maxFileBytes": 1,
                      "maxFileTextChars": 999999,
                      "downloadTimeoutSeconds": 999,
                      "allowedHosts": [" Example.COM ", "bad host", ""]
                    }
                  }
                }
                """, StandardCharsets.UTF_8);
        MCAgentConfig config = MCAgentConfig.load(dir);

        assertEquals(1, config.agent.attachments.maxPerMessage);
        assertEquals(65536, config.agent.attachments.maxImageBytes);
        assertEquals(104857600, config.agent.attachments.maxVideoBytes);
        assertEquals(1024, config.agent.attachments.maxFileBytes);
        assertEquals(20000, config.agent.attachments.maxFileTextChars);
        assertEquals(60, config.agent.attachments.downloadTimeoutSeconds);
        assertEquals(java.util.List.of("example.com"), config.agent.attachments.allowedHosts);
    }

    @Test
    void groupMessageDefaultsAndOutOfRangeValuesAreClamped(@TempDir Path dir) throws Exception {
        MCAgentConfig defaults = MCAgentConfig.load(dir);
        assertFalse(defaults.groupMessages.enabled);
        assertEquals(500, defaults.groupMessages.maxMessages);
        assertFalse(defaults.groupMessages.activation.enabled);
        assertTrue(defaults.gameChat.enabled);
        assertEquals(java.util.List.of("MCAgent"), defaults.botNames);
        assertEquals(10, defaults.groupMessages.activation.batchSeconds);
        assertEquals(30, defaults.groupMessages.activation.cooldownSeconds);
        assertEquals(30, defaults.groupMessages.activation.botPerMinute);
        assertEquals(20, defaults.groupMessages.activation.groupPerMinute);
        assertEquals(1000, defaults.groupMessages.activation.groupPerDay);

        Files.writeString(dir.resolve(MCAgentConfig.FILE_NAME), """
                {
                  "botNames": [" MCAgent ", "MCAgent", "", "小助手"],
                  "groupMessages": {
                    "maxMessages": 5,
                    "activation": {
                      "batchSeconds": 1,
                      "cooldownSeconds": 9999,
                      "botPerMinute": 999,
                      "groupPerMinute": 0,
                      "groupPerDay": 99999
                    }
                  }
                }
                """, StandardCharsets.UTF_8);
        MCAgentConfig config = MCAgentConfig.load(dir);

        assertEquals(20, config.groupMessages.maxMessages);
        assertEquals(3, config.groupMessages.activation.batchSeconds);
        assertEquals(600, config.groupMessages.activation.cooldownSeconds);
        assertEquals(60, config.groupMessages.activation.botPerMinute);
        assertEquals(1, config.groupMessages.activation.groupPerMinute);
        assertEquals(1000, config.groupMessages.activation.groupPerDay);
        assertEquals(java.util.List.of("MCAgent", "小助手"), config.botNames);
    }
}
