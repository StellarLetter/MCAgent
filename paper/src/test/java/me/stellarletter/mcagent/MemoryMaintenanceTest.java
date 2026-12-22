package me.stellarletter.mcagent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.google.gson.JsonObject;

class MemoryMaintenanceTest {
    private static final ConversationStore.Key KEY = new ConversationStore.Key("group-1", "member-1");
    @TempDir
    Path dir;

    private static MCAgentConfig.Agent agentConfig() {
        MCAgentConfig.Agent agent = new MCAgentConfig.Agent();
        agent.memory.background.everyMessages = 2;
        agent.memory.background.dailyAddQuota = 5;
        return agent;
    }

    private static ModelTurn finalTurn(String content) {
        JsonObject message = new JsonObject();
        message.addProperty("role", "assistant");
        message.addProperty("content", content);
        return new ModelTurn(message, List.of(), content);
    }

    private static AgentModel model(String content, List<List<JsonObject>> captured) {
        return (messages, tools, timeout) -> {
            if (captured != null) {
                captured.add(new ArrayList<>(messages));
            }
            return finalTurn(content);
        };
    }

    private static List<ConversationStore.Message> recent() {
        return List.of(new ConversationStore.Message("user", "我喜欢红石自动化"),
                new ConversationStore.Message("assistant", "记下了，你喜欢红石自动化"));
    }

    @Test
    void processSavesSummaryAndExtractedMemories() {
        MCAgentConfig.Agent config = agentConfig();
        MemoryStore memory = new MemoryStore(dir, config.memory);
        MemorySummaryStore summaries = new MemorySummaryStore(dir, 300, 3600, 10);
        ConversationStore conversations = new ConversationStore(true, 8, 600, 256);
        List<List<JsonObject>> requests = new ArrayList<>();
        String content = "{\"summary\":\"用户喜欢红石自动化\",\"memories\":[{\"kind\":\"preference\","
                + "\"text\":\"喜欢红石自动化\",\"importance\":4}]}";
        MemoryMaintenance maintenance = new MemoryMaintenance(model(content, requests), memory, summaries,
                conversations, config);

        maintenance.process(KEY, "msg-1", recent(), null, List.of());

        assertEquals(1, memory.size());
        MemoryStore.Entry entry = memory.entriesForUser("group-1", "member-1").get(0);
        assertEquals("喜欢红石自动化", entry.text());
        assertEquals(MemoryStore.Kind.PREFERENCE, entry.kind());
        assertEquals("auto", entry.source());
        assertEquals("用户喜欢红石自动化", summaries.textFor(KEY, System.currentTimeMillis()));
        assertEquals(1, requests.size());
        List<JsonObject> sent = requests.get(0);
        assertEquals(2, sent.size());
        assertEquals("system", sent.get(0).get("role").getAsString());
        assertTrue(sent.get(0).get("content").getAsString().contains("JSON"));
        assertTrue(sent.get(1).get("content").getAsString().contains("我喜欢红石自动化"));
        assertTrue(maintenance.stats().contains("done=1"));
    }

    @Test
    void modelCanUpdateDeleteAndAddGroupMemories() {
        MCAgentConfig.Agent config = agentConfig();
        MemoryStore memory = new MemoryStore(dir, config.memory);
        MemorySummaryStore summaries = new MemorySummaryStore(dir, 500, 3600, 10);
        ConversationStore conversations = new ConversationStore(true, 8, 600, 256);
        AgentRequest request = new AgentRequest("msg-1", "group-1", "member-1", "nick", "hi");
        String keepId = memory.save(request, "旧偏好", MemoryStore.Kind.PREFERENCE, 4, null, null).id();
        String deleteId = memory.save(request, "该删掉", MemoryStore.Kind.NOTE, 1, null, null).id();
        String content = "{\"summary\":\"摘要\",\"memories\":["
                + "{\"op\":\"update\",\"id\":\"" + keepId + "\",\"text\":\"新偏好\",\"importance\":5},"
                + "{\"op\":\"add\",\"scope\":\"group\",\"kind\":\"plan\",\"text\":\"全群约定\",\"importance\":4},"
                + "{\"op\":\"delete\",\"id\":\"" + deleteId + "\"}]}";
        MemoryMaintenance maintenance = new MemoryMaintenance(model(content, null), memory, summaries,
                conversations, config);

        maintenance.process(KEY, "msg-1", recent(), null,
                memory.editableEntries("group-1", "member-1"));

        List<String> userTexts = memory.entriesForUser("group-1", "member-1").stream()
                .map(MemoryStore.Entry::text).toList();
        assertTrue(userTexts.contains("新偏好"));
        assertFalse(userTexts.contains("旧偏好"));
        assertFalse(userTexts.contains("该删掉"));
        assertTrue(memory.editableEntries("group-1", "member-1").stream()
                .anyMatch(entry -> entry.scope() == MemoryStore.Scope.GROUP
                        && entry.text().equals("全群约定")));
        assertTrue(maintenance.stats().contains("added=1"));
        assertTrue(maintenance.stats().contains("updated=1"));
        assertTrue(maintenance.stats().contains("deleted=1"));
    }

    @Test
    void invalidJsonIsIgnoredWithoutSavingAnything() {
        MCAgentConfig.Agent config = agentConfig();
        MemoryStore memory = new MemoryStore(dir, config.memory);
        MemorySummaryStore summaries = new MemorySummaryStore(dir, 300, 3600, 10);
        MemoryMaintenance maintenance = new MemoryMaintenance(model("not json at all", null), memory, summaries,
                new ConversationStore(true, 8, 600, 256), config);

        maintenance.process(KEY, "msg-1", recent(), null, List.of());

        assertEquals(0, memory.size());
        assertNull(summaries.textFor(KEY, System.currentTimeMillis()));
        assertTrue(maintenance.stats().contains("failed=1"));
    }

    @Test
    void dailyQuotaLimitsAutomaticAdds() {
        MCAgentConfig.Agent config = agentConfig();
        config.memory.background.dailyAddQuota = 1;
        MemoryStore memory = new MemoryStore(dir, config.memory);
        MemorySummaryStore summaries = new MemorySummaryStore(dir, 300, 3600, 10);
        String content = "{\"summary\":\"摘要\",\"memories\":["
                + "{\"kind\":\"fact\",\"text\":\"事实一\",\"importance\":3},"
                + "{\"kind\":\"fact\",\"text\":\"事实二\",\"importance\":3}]}";
        MemoryMaintenance maintenance = new MemoryMaintenance(model(content, null), memory, summaries,
                new ConversationStore(true, 8, 600, 256), config);

        maintenance.process(KEY, "msg-1", recent(), null, List.of());

        assertEquals(1, memory.size());
        assertEquals("事实一", memory.entriesForUser("group-1", "member-1").get(0).text());
    }

    @Test
    void disabledBackgroundIsNotScheduled() throws Exception {
        MCAgentConfig.Agent config = agentConfig();
        config.memory.background.enabled = false;
        List<List<JsonObject>> requests = new ArrayList<>();
        MemoryStore memory = new MemoryStore(dir, config.memory);
        MemorySummaryStore summaries = new MemorySummaryStore(dir, 300, 3600, 10);
        ConversationStore conversations = new ConversationStore(true, 8, 600, 256);
        conversations.appendExchange(KEY, "u", "a", System.currentTimeMillis());
        MemoryMaintenance maintenance = new MemoryMaintenance(model("{}", requests), memory, summaries,
                conversations, config);

        maintenance.afterExchange(KEY, "msg-1");
        Thread.sleep(100L);

        assertEquals(0, requests.size());
        assertTrue(maintenance.stats().contains("jobs=0"));
        maintenance.close();
    }
}
