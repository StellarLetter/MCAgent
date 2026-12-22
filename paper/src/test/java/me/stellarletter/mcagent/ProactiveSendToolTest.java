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

class ProactiveSendToolTest {
    @Test
    void sendsPartsWithoutMessageIdOnlyInProactiveRounds(@TempDir Path dir) {
        List<String> sent = new ArrayList<>();
        List<String> messageIds = new ArrayList<>();
        List<Integer> seqs = new ArrayList<>();
        ReplySender sender = (group, content, messageId, seq) -> {
            sent.add(content);
            messageIds.add(messageId);
            seqs.add(seq);
        };
        ProactiveSendTool tool = new ProactiveSendTool(sender,
                new ProactiveMessageLimiter(30, 20, 1000, dir.resolve("state.json")), 40);
        AgentRequest normal = new AgentRequest("m1", "g1", "u1", "小明", "hi");
        AgentRequest proactive = AgentRequest.proactive(
                new GroupAtMessage("m1", "g1", "u1", "小明", "hi"), "hi", null, List.of());

        assertFalse(tool.availableFor(normal));
        assertTrue(tool.availableFor(proactive));

        JsonObject args = new JsonObject();
        args.addProperty("text", "简".repeat(90));

        JsonObject rejected = tool.invoke(args, new ToolContext(null, normal));
        assertFalse(rejected.get("ok").getAsBoolean());
        assertEquals(0, sent.size());

        JsonObject result = tool.invoke(args, new ToolContext(null, proactive));
        assertTrue(result.get("ok").getAsBoolean());
        assertEquals(3, result.get("parts_sent").getAsInt());
        assertEquals(3, sent.size());
        assertEquals("简".repeat(90), result.get("sent").getAsString());
        for (String id : messageIds) {
            assertNull(id);
        }
        for (int seq : seqs) {
            assertEquals(0, seq);
        }
    }

    @Test
    void gameSendToolIsOnlyAvailableInGameProactiveRounds(@TempDir Path dir) {
        List<String> sent = new ArrayList<>();
        ProactiveSendTool tool = new ProactiveSendTool(
                (group, content, messageId, seq) -> sent.add(content),
                new ProactiveMessageLimiter(30, 20, 1000, dir.resolve("state.json")), 40, () -> true, true);
        AgentRequest qqProactive = AgentRequest.proactive(
                new GroupAtMessage("m1", "g1", "u1", "小明", "hi"), "hi", null, List.of());
        AgentRequest gameProactive = AgentRequest.proactive(
                new GroupAtMessage("m2", AgentRequest.GAME_GROUP_ID, "u2", "Steve", "hi"), "hi", null, List.of());
        AgentRequest gameNormal = new AgentRequest("m3", AgentRequest.GAME_GROUP_ID, "u2", "Steve", "hi");

        assertEquals("send_game_message", tool.spec().name());
        assertFalse(tool.availableFor(qqProactive));
        assertFalse(tool.availableFor(gameNormal));
        assertTrue(tool.availableFor(gameProactive));
        ProactiveSendTool qqTool = new ProactiveSendTool(
                (group, content, messageId, seq) -> sent.add(content),
                new ProactiveMessageLimiter(30, 20, 1000, dir.resolve("state-qq.json")), 40);
        assertTrue(qqTool.availableFor(qqProactive));
        assertFalse(qqTool.availableFor(gameProactive));

        JsonObject args = new JsonObject();
        args.addProperty("text", "我在。");
        JsonObject result = tool.invoke(args, new ToolContext(null, gameProactive));
        assertTrue(result.get("ok").getAsBoolean());
        assertEquals(List.of("我在。"), sent);
    }

    @Test
    void emptyTextIsRejectedBeforeSending(@TempDir Path dir) {
        List<String> sent = new ArrayList<>();
        ProactiveSendTool tool = new ProactiveSendTool((group, content, messageId, seq) -> sent.add(content),
                new ProactiveMessageLimiter(30, 20, 1000, dir.resolve("state.json")), 160);
        AgentRequest proactive = AgentRequest.proactive(
                new GroupAtMessage("m1", "g1", "u1", "小明", "hi"), "hi", null, List.of());
        JsonObject args = new JsonObject();
        args.addProperty("text", " <@someone> ");

        JsonObject result = tool.invoke(args, new ToolContext(null, proactive));

        assertFalse(result.get("ok").getAsBoolean());
        assertEquals(0, sent.size());
    }

    @Test
    void localLimiterDenialAndApiErrorAreReported(@TempDir Path dir) {
        List<String> sent = new ArrayList<>();
        ProactiveMessageLimiter limiter = new ProactiveMessageLimiter(30, 1, 1000, dir.resolve("state.json"));
        ReplySender sender = (group, content, messageId, seq) -> sent.add(content);
        ProactiveSendTool tool = new ProactiveSendTool(sender, limiter, 160);
        AgentRequest proactive = AgentRequest.proactive(
                new GroupAtMessage("m1", "g1", "u1", "小明", "hi"), "hi", null, List.of());
        JsonObject args = new JsonObject();
        args.addProperty("text", "一次");

        assertTrue(tool.invoke(args, new ToolContext(null, proactive)).get("ok").getAsBoolean());
        JsonObject denied = tool.invoke(args, new ToolContext(null, proactive));
        assertFalse(denied.get("ok").getAsBoolean());
        assertTrue(denied.get("error").getAsString().contains("limit"));
        assertEquals(1, sent.size());

        ReplySender failing = (group, content, messageId, seq) -> {
            throw new QQApiException(40034105, "no permission");
        };
        ProactiveSendTool failingTool = new ProactiveSendTool(failing,
                new ProactiveMessageLimiter(30, 20, 1000, dir.resolve("state2.json")), 160);
        JsonObject failed = failingTool.invoke(args, new ToolContext(null, proactive));
        assertFalse(failed.get("ok").getAsBoolean());
        assertTrue(failed.get("error").getAsString().contains("40034105"));
    }
}
