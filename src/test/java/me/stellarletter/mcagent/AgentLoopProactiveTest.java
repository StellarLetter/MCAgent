package me.stellarletter.mcagent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

class AgentLoopProactiveTest {
    @Test
    void proactiveRoundRecordsOnlyExplicitlySentMessage(@TempDir Path dir) throws Exception {
        List<String> sent = new ArrayList<>();
        ProactiveSendTool sendTool = new ProactiveSendTool(
                (group, content, messageId, seq) -> sent.add(content),
                new ProactiveMessageLimiter(30, 20, 1000, dir.resolve("state.json")), 160);
        ToolRegistry registry = new ToolRegistry(List.of(sendTool));
        ConversationStore conversations = new ConversationStore(true, 8, 600, 256);
        List<List<JsonObject>> requests = new ArrayList<>();
        List<List<ToolSpec>> toolLists = new ArrayList<>();
        Deque<ModelTurn> turns = new ArrayDeque<>(List.of(
                toolTurn("c1", "send_group_message", "{\"text\":\"我在。\"}"),
                finalTurn("内部总结")));
        AgentModel model = (messages, tools, timeout) -> {
            requests.add(snapshot(messages));
            toolLists.add(List.copyOf(tools));
            return turns.removeFirst();
        };
        AgentLoop loop = new AgentLoop(model, registry,
                (call, request) -> invoke(registry, call, request),
                conversations, new MCAgentConfig.Agent(),
                new MCAgentPrompts.Content("system test", "群友「{nickname}」说：{message}"));
        AgentRequest request = AgentRequest.proactive(
                new GroupAtMessage("m1", "g1", "u1", "小明", "MCAgent 你好"), "MCAgent 你好", null, List.of());

        String finalText = loop.run(request);

        assertEquals("内部总结", finalText);
        assertEquals(List.of("我在。"), sent);
        assertTrue(toolLists.get(0).stream().anyMatch(spec -> spec.name().equals("send_group_message")));
        String system = requests.get(0).get(0).get("content").getAsString();
        assertTrue(system.contains("【主动激活】"));
        assertTrue(system.contains("send_group_message"));
        List<ConversationStore.Message> history = conversations.recent(
                new ConversationStore.Key("g1", "u1"), System.currentTimeMillis());
        assertEquals(2, history.size());
        assertEquals("MCAgent 你好", history.get(0).content());
        assertEquals("我在。", history.get(1).content());
    }

    @Test
    void gameProactiveRoundUsesGameRulesAndOnlyTheGameSendTool(@TempDir Path dir) throws Exception {
        List<String> sent = new ArrayList<>();
        ProactiveMessageLimiter limiter = new ProactiveMessageLimiter(30, 20, 1000, dir.resolve("state.json"));
        ProactiveSendTool qqTool = new ProactiveSendTool(
                (group, content, messageId, seq) -> sent.add(content), limiter, 160);
        ProactiveSendTool gameTool = new ProactiveSendTool(
                (group, content, messageId, seq) -> sent.add(content), limiter, 160, () -> true, true);
        ToolRegistry registry = new ToolRegistry(List.of(qqTool, gameTool));
        ConversationStore conversations = new ConversationStore(true, 8, 600, 256);
        List<List<JsonObject>> requests = new ArrayList<>();
        List<List<ToolSpec>> toolLists = new ArrayList<>();
        Deque<ModelTurn> turns = new ArrayDeque<>(List.of(
                toolTurn("c1", "send_game_message", "{\"text\":\"我在。\"}"),
                finalTurn("内部总结")));
        AgentModel model = (messages, tools, timeout) -> {
            requests.add(snapshot(messages));
            toolLists.add(List.copyOf(tools));
            return turns.removeFirst();
        };
        AgentLoop loop = new AgentLoop(model, registry,
                (call, request) -> invoke(registry, call, request),
                conversations, new MCAgentConfig.Agent(),
                new MCAgentPrompts.Content("system test", "群友「{nickname}」说：{message}"));
        AgentRequest request = AgentRequest.proactive(new GroupAtMessage("m1", AgentRequest.GAME_GROUP_ID,
                "u1", "Steve", "MCAgent 你好"), "MCAgent 你好", null, List.of());

        String finalText = loop.run(request);

        assertEquals("内部总结", finalText);
        assertEquals(List.of("我在。"), sent);
        assertTrue(toolLists.get(0).stream().anyMatch(spec -> spec.name().equals("send_game_message")));
        assertTrue(toolLists.get(0).stream().noneMatch(spec -> spec.name().equals("send_group_message")));
        String system = requests.get(0).get(0).get("content").getAsString();
        assertTrue(system.contains("【游戏内聊天】"));
        assertTrue(system.contains("【主动激活】"));
        assertTrue(system.contains("send_game_message"));
        assertTrue(conversations.recent(new ConversationStore.Key(AgentRequest.GAME_GROUP_ID, "u1"),
                System.currentTimeMillis()).size() == 2);
    }

    @Test
    void silentProactiveRoundSendsNothingAndLeavesNoHistory(@TempDir Path dir) throws Exception {
        List<String> sent = new ArrayList<>();
        ProactiveSendTool sendTool = new ProactiveSendTool(
                (group, content, messageId, seq) -> sent.add(content),
                new ProactiveMessageLimiter(30, 20, 1000, dir.resolve("state.json")), 160);
        ToolRegistry registry = new ToolRegistry(List.of(sendTool));
        ConversationStore conversations = new ConversationStore(true, 8, 600, 256);
        AgentModel model = (messages, tools, timeout) -> finalTurn("不需要回复");
        AgentLoop loop = new AgentLoop(model, registry,
                (call, request) -> invoke(registry, call, request),
                conversations, new MCAgentConfig.Agent(),
                new MCAgentPrompts.Content("system test", "群友「{nickname}」说：{message}"));

        String finalText = loop.run(AgentRequest.proactive(
                new GroupAtMessage("m1", "g1", "u1", "小明", "MCAgent 你好"), "MCAgent 你好", null, List.of()));

        assertEquals("不需要回复", finalText);
        assertTrue(sent.isEmpty());
        assertTrue(conversations.recent(new ConversationStore.Key("g1", "u1"),
                System.currentTimeMillis()).isEmpty());
    }

    @Test
    void sendToolIsHiddenFromNormalRounds(@TempDir Path dir) throws Exception {
        ProactiveSendTool sendTool = new ProactiveSendTool(
                (group, content, messageId, seq) -> {
                    throw new AssertionError("normal round must not send");
                },
                new ProactiveMessageLimiter(30, 20, 1000, dir.resolve("state.json")), 160);
        ToolRegistry registry = new ToolRegistry(List.of(sendTool));
        List<List<ToolSpec>> toolLists = new ArrayList<>();
        AgentModel model = (messages, tools, timeout) -> {
            toolLists.add(List.copyOf(tools));
            return finalTurn("好的");
        };
        AgentLoop loop = new AgentLoop(model, registry,
                (call, request) -> invoke(registry, call, request),
                new ConversationStore(true, 8, 600, 256), new MCAgentConfig.Agent(),
                new MCAgentPrompts.Content("system test", "群友「{nickname}」说：{message}"));

        loop.run(new AgentRequest("m1", "g1", "u1", "小明", "在线几个人？"));

        assertTrue(toolLists.get(0).isEmpty());
    }

    @Test
    void emptyFinalTextIsAllowedOnlyInProactiveRounds(@TempDir Path dir) throws Exception {
        ProactiveSendTool sendTool = new ProactiveSendTool(
                (group, content, messageId, seq) -> {
                },
                new ProactiveMessageLimiter(30, 20, 1000, dir.resolve("state.json")), 160);
        ToolRegistry registry = new ToolRegistry(List.of(sendTool));
        AgentLoop loop = new AgentLoop((messages, tools, timeout) -> finalTurn(""), registry,
                (call, request) -> invoke(registry, call, request),
                new ConversationStore(true, 8, 600, 256), new MCAgentConfig.Agent(),
                new MCAgentPrompts.Content("system test", "群友「{nickname}」说：{message}"));

        assertEquals("", loop.run(AgentRequest.proactive(
                new GroupAtMessage("m1", "g1", "u1", "小明", "MCAgent？"), "MCAgent？", null, List.of())));
    }

    private static ToolResult invoke(ToolRegistry registry, ToolCall call, AgentRequest request) {
        AgentTool tool = registry.find(call.name());
        if (tool == null || !tool.availableFor(request)) {
            return ToolResult.error("tool not available in this round");
        }
        JsonObject args = JsonParser.parseString(call.argumentsJson()).getAsJsonObject();
        try {
            return ToolResult.ok(tool.invoke(args, new ToolContext(null, request)));
        } catch (Exception e) {
            return ToolResult.error("tool failed: " + e);
        }
    }

    private static List<JsonObject> snapshot(List<JsonObject> messages) {
        List<JsonObject> copy = new ArrayList<>();
        for (JsonObject message : messages) {
            copy.add(message.deepCopy());
        }
        return copy;
    }

    private static ModelTurn finalTurn(String text) {
        JsonObject message = new JsonObject();
        message.addProperty("role", "assistant");
        message.addProperty("content", text);
        return new ModelTurn(message, List.of(), text);
    }

    private static ModelTurn toolTurn(String id, String name, String arguments) {
        JsonObject function = new JsonObject();
        function.addProperty("name", name);
        function.addProperty("arguments", arguments);
        JsonObject call = new JsonObject();
        call.addProperty("id", id);
        call.addProperty("type", "function");
        call.add("function", function);
        JsonArray calls = new JsonArray();
        calls.add(call);

        JsonObject message = new JsonObject();
        message.addProperty("role", "assistant");
        message.addProperty("content", "");
        message.add("tool_calls", calls);
        return new ModelTurn(message, List.of(new ToolCall(id, name, arguments)), "");
    }
}
