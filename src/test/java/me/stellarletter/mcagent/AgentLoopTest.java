package me.stellarletter.mcagent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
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

class AgentLoopTest {
    private static final MCAgentPrompts.Content PROMPTS =
            new MCAgentPrompts.Content("system test", "群友「{nickname}」说：{message}");

    @Test
    void answerWithoutToolsAndStoresHistory() throws Exception {
        List<List<JsonObject>> requests = new ArrayList<>();
        AgentModel model = capturing(requests, finalTurn("你好，我在。"));
        AgentLoop loop = loop(model, (call, request) -> {
            throw new AssertionError("no tool expected");
        }, policy(4, 4));

        String reply = loop.run(request());

        assertEquals("你好，我在。", reply);
        assertEquals(1, requests.size());
        assertEquals("system", requests.get(0).get(0).get("role").getAsString());
        String system = requests.get(0).get(0).get("content").getAsString();
        assertTrue(system.startsWith("system test"));
        assertTrue(system.contains("尚未通过服务端控制台认证"));
        assertEquals("user", requests.get(0).get(requests.get(0).size() - 1).get("role").getAsString());
        assertTrue(requests.get(0).get(requests.get(0).size() - 1).get("content").getAsString().contains("在线几个人"));
    }

    @Test
    void toolCallIsExecutedAndResultIsReturnedToNextModelCall() throws Exception {
        List<List<JsonObject>> requests = new ArrayList<>();
        List<ToolCall> toolCalls = new ArrayList<>();
        AgentModel model = capturing(requests, toolTurn("call-1", "get_server_status"), finalTurn("当前在线 3 人。"));
        ToolInvoker invoker = (call, request) -> {
            toolCalls.add(call);
            JsonObject data = new JsonObject();
            data.addProperty("online", 3);
            return ToolResult.ok(data);
        };
        AgentLoop loop = loop(model, invoker, policy(4, 4));

        String reply = loop.run(request());

        assertEquals("当前在线 3 人。", reply);
        assertEquals(1, toolCalls.size());
        assertEquals("get_server_status", toolCalls.get(0).name());
        assertEquals(2, requests.size());

        List<JsonObject> secondRequest = requests.get(1);
        assertEquals("assistant", secondRequest.get(secondRequest.size() - 2).get("role").getAsString());
        JsonObject toolMessage = secondRequest.get(secondRequest.size() - 1);
        assertEquals("tool", toolMessage.get("role").getAsString());
        assertEquals("call-1", toolMessage.get("tool_call_id").getAsString());
        assertEquals("get_server_status", toolMessage.get("name").getAsString());
        assertTrue(toolMessage.get("content").getAsString().contains("\"online\":3"));
    }

    @Test
    void stepLimitStopsAfterConfiguredSteps() {
        AgentModel model = capturing(new ArrayList<>(),
                toolTurn("call-1", "get_server_status"),
                toolTurn("call-2", "get_server_status"));
        AgentLoop loop = loop(model, (call, request) -> ToolResult.ok(new JsonObject()), policy(2, 4));

        assertThrows(Exception.class, () -> loop.run(request()));
    }

    @Test
    void emptyFinalAnswerIsRejected() {
        AgentLoop loop = loop(capturing(new ArrayList<>(), finalTurn("")), (call, request) ->
                ToolResult.ok(new JsonObject()), policy(4, 4));

        assertThrows(Exception.class, () -> loop.run(request()));
    }

    @Test
    void toolCallLimitStopsBeforeInvokingAnyToolInThatTurn() {
        AgentModel model = capturing(new ArrayList<>(), twoToolTurn());
        MCAgentConfig.Agent policy = policy(4, 1);
        AgentLoop loop = loop(model, (call, request) -> {
            throw new AssertionError("tool must not run over the limit");
        }, policy);

        assertThrows(Exception.class, () -> loop.run(request()));
    }

    @Test
    void historyIsFedIntoNextRequest() throws Exception {
        List<List<JsonObject>> requests = new ArrayList<>();
        Deque<ModelTurn> turns = new ArrayDeque<>(List.of(finalTurn("我在。"), finalTurn("还在。")));
        AgentModel model = (messages, tools, timeout) -> {
            requests.add(snapshot(messages));
            return turns.removeFirst();
        };
        ConversationStore conversations = new ConversationStore(true, 8, 600, 256);
        AgentLoop loop = new AgentLoop(model, registry(), (call, request) -> ToolResult.ok(new JsonObject()),
                conversations, policy(4, 4), PROMPTS);

        loop.run(request());
        loop.run(request());

        assertEquals(2, requests.size());
        List<JsonObject> second = requests.get(1);
        assertTrue(second.stream().anyMatch(m -> "我在。".equals(GroupAtMessage.str(m, "content", ""))));
    }

    @Test
    void memoryBlockIsInjectedBeforeIdentityNote(@TempDir Path dir) throws Exception {
        MemoryStore memory = new MemoryStore(dir, new MCAgentConfig.Memory());
        memory.save(request(), "喜欢红石", MemoryStore.Kind.PREFERENCE, 4, null, null);
        MemorySummaryStore summaries = new MemorySummaryStore(dir, 300, 3600, 10);
        summaries.put(new ConversationStore.Key("group-1", "member-1"), "之前聊过红石",
                System.currentTimeMillis());
        List<List<JsonObject>> requests = new ArrayList<>();
        AgentModel model = capturing(requests, finalTurn("好"));
        MCAgentConfig.Agent policy = policy(4, 4);
        AgentLoop loop = new AgentLoop(model, registry(), (call, request) -> ToolResult.ok(new JsonObject()),
                new ConversationStore(policy.history.enabled, policy.history.maxMessages,
                        policy.history.ttlSeconds, policy.history.maxSessions),
                policy, PROMPTS, null, memory, summaries, null);

        loop.run(request());

        String system = requests.get(0).get(0).get("content").getAsString();
        assertTrue(system.contains("## 记忆"));
        assertTrue(system.contains("喜欢红石"));
        assertTrue(system.contains("之前聊过红石"));
        assertTrue(system.indexOf("## 记忆") < system.indexOf("系统身份备注：当前"));
    }

    @Test
    void workspaceRulesComeBeforeIdentityNoteAndSudoGatesFileScopes(@TempDir Path dir) throws Exception {
        WorkspaceStore workspace = new WorkspaceStore(dir.resolve("config"),
                dir.resolve("config").resolve("mcagent"), dir, new MCAgentConfig.Workspace());
        List<List<JsonObject>> requests = new ArrayList<>();
        AgentModel model = capturing(requests, finalTurn("好"), finalTurn("好"));
        MCAgentConfig.Agent policy = policy(4, 4);
        AgentLoop loop = new AgentLoop(model, registry(), (call, request) -> ToolResult.ok(new JsonObject()),
                new ConversationStore(policy.history.enabled, policy.history.maxMessages,
                        policy.history.ttlSeconds, policy.history.maxSessions),
                policy, PROMPTS, null, null, null, null, workspace);

        loop.run(new AgentRequest("message-1", "group-1", "member-1", "小明", "改文件",
                QQAuthRole.OWNER, true));
        String sudoSystem = requests.get(0).get(0).get("content").getAsString();
        assertTrue(sudoSystem.contains("【文件工作区】"));
        assertTrue(sudoSystem.indexOf("【文件工作区】") < sudoSystem.indexOf("系统身份备注：当前"));
        assertTrue(sudoSystem.contains("scope=shared、safe、any"));
        assertTrue(sudoSystem.contains("workspace_delete"));

        loop.run(new AgentRequest("message-2", "group-1", "member-2", "小红", "看看文件"));
        String guestSystem = requests.get(1).get(0).get("content").getAsString();
        assertTrue(guestSystem.contains("文件工具只能使用 scope=shared"));
        assertTrue(guestSystem.indexOf("【文件工作区】") < guestSystem.indexOf("系统身份备注：当前"));
    }

    @Test
    void debugPromptRoundSkipsHistoryAndMemory(@TempDir Path dir) throws Exception {
        MemoryStore memory = new MemoryStore(dir, new MCAgentConfig.Memory());
        memory.save(request(), "喜欢红石", MemoryStore.Kind.PREFERENCE, 4, null, null);
        List<List<JsonObject>> requests = new ArrayList<>();
        AgentModel model = capturing(requests, finalTurn("我在。"), finalTurn("好"), finalTurn("还在。"));
        MCAgentConfig.Agent policy = policy(4, 4);
        ConversationStore conversations = new ConversationStore(true, 8, 600, 256);
        AgentLoop loop = new AgentLoop(model, registry(), (call, request) -> ToolResult.ok(new JsonObject()),
                conversations, policy, PROMPTS, null, memory, null, null);

        loop.run(request());
        loop.run(request().withPromptOverride("DEBUG PROMPT"));
        loop.run(request());

        List<JsonObject> debugRequest = requests.get(1);
        assertEquals(2, debugRequest.size());
        assertEquals("DEBUG PROMPT", debugRequest.get(0).get("content").getAsString());
        assertEquals("在线几个人？", debugRequest.get(1).get("content").getAsString());
        String system = requests.get(2).get(0).get("content").getAsString();
        assertTrue(system.startsWith("system test"));
        assertTrue(system.contains("## 记忆"));
        // The debug round read and wrote no history: the third request only sees the first exchange.
        assertTrue(requests.get(2).stream().anyMatch(m -> "我在。".equals(GroupAtMessage.str(m, "content", ""))));
        assertTrue(requests.get(2).stream().noneMatch(m -> "好".equals(GroupAtMessage.str(m, "content", ""))));
    }

    private static AgentLoop loop(AgentModel model, ToolInvoker invoker, MCAgentConfig.Agent policy) {
        return new AgentLoop(model, registry(), invoker, new ConversationStore(
                policy.history.enabled, policy.history.maxMessages, policy.history.ttlSeconds,
                policy.history.maxSessions), policy, PROMPTS);
    }

    private static ToolRegistry registry() {
        AgentTool tool = new AgentTool() {
            @Override
            public ToolSpec spec() {
                return new ToolSpec("get_server_status", "test", new JsonObject(), true);
            }

            @Override
            public JsonObject invoke(JsonObject args, ToolContext context) {
                return new JsonObject();
            }
        };
        return new ToolRegistry(List.of(tool));
    }

    private static AgentModel capturing(List<List<JsonObject>> requests, ModelTurn... turns) {
        Deque<ModelTurn> queue = new ArrayDeque<>(List.of(turns));
        return (messages, tools, timeout) -> {
            requests.add(snapshot(messages));
            if (queue.isEmpty()) {
                throw new AssertionError("unexpected extra model call");
            }
            return queue.removeFirst();
        };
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

    private static ModelTurn toolTurn(String id, String name) {
        JsonObject call = toolCallJson(id, name);
        JsonArray calls = new JsonArray();
        calls.add(call);

        JsonObject message = new JsonObject();
        message.addProperty("role", "assistant");
        message.addProperty("content", "");
        message.add("tool_calls", calls);
        return new ModelTurn(message, List.of(new ToolCall(id, name, "{}")), "");
    }

    private static ModelTurn twoToolTurn() {
        JsonArray calls = new JsonArray();
        calls.add(toolCallJson("call-1", "get_server_status"));
        calls.add(toolCallJson("call-2", "list_players"));
        JsonObject message = new JsonObject();
        message.addProperty("role", "assistant");
        message.addProperty("content", "");
        message.add("tool_calls", calls);
        return new ModelTurn(message, List.of(
                new ToolCall("call-1", "get_server_status", "{}"),
                new ToolCall("call-2", "list_players", "{}")), "");
    }

    private static JsonObject toolCallJson(String id, String name) {
        JsonObject function = new JsonObject();
        function.addProperty("name", name);
        function.addProperty("arguments", "{}");
        JsonObject call = new JsonObject();
        call.addProperty("id", id);
        call.addProperty("type", "function");
        call.add("function", function);
        return call;
    }

    private static AgentRequest request() {
        return new AgentRequest("message-1", "group-1", "member-1", "小明", "在线几个人？");
    }

    private static MCAgentConfig.Agent policy(int maxSteps, int maxToolCalls) {
        MCAgentConfig.Agent policy = new MCAgentConfig.Agent();
        policy.maxSteps = maxSteps;
        policy.maxToolCalls = maxToolCalls;
        policy.requestTimeoutSeconds = 30;
        return policy;
    }
}
