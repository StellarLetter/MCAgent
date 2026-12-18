package me.stellarletter.qqagent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;

class AgentCoreTest {
    private static final GroupAtMessage MESSAGE =
            new GroupAtMessage("message-1", "group-1", "member-1", "小明", "在线几个人？");

    @Test
    void sanitizesFinalReplyAndSendsPassiveReply() {
        AtomicReference<String> sent = new AtomicReference<>();
        AgentCore core = core((messages, tools, timeout) -> finalTurn("你好 https://example.com"), null,
                (group, content, messageId, seq) -> sent.set(content));

        core.handle(MESSAGE);

        assertEquals("你好 （链接已省略）", sent.get());
    }

    @Test
    void modelFailureGetsFallback() {
        AtomicReference<String> sent = new AtomicReference<>();
        AgentCore core = core((messages, tools, timeout) -> {
            throw new IllegalStateException("model offline");
        }, null, (group, content, messageId, seq) -> sent.set(content));

        core.handle(MESSAGE);

        assertEquals(AgentCore.FALLBACK_REPLY, sent.get());
    }

    @Test
    void closedCoreDoesNotSend() {
        AtomicReference<String> sent = new AtomicReference<>();
        AgentCore core = core((messages, tools, timeout) -> finalTurn("你好"), null,
                (group, content, messageId, seq) -> sent.set(content));
        core.close();

        core.handle(MESSAGE);

        assertNull(sent.get());
    }

    private static AgentCore core(AgentModel model, ToolInvoker invoker, ReplySender sender) {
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
        ToolRegistry registry = new ToolRegistry(java.util.List.of(tool));
        QQAgentConfig.Agent policy = new QQAgentConfig.Agent();
        AgentLoop loop = new AgentLoop(model, registry,
                invoker == null ? (call, request) -> ToolResult.ok(new JsonObject()) : invoker,
                new ConversationStore(true, 8, 600, 256), policy,
                new QQAgentPrompts.Content("system test", "群友「{nickname}」说：{message}"));
        return new AgentCore(loop, sender, 1000, 160);
    }

    private static ModelTurn finalTurn(String text) {
        JsonObject message = new JsonObject();
        message.addProperty("role", "assistant");
        message.addProperty("content", text);
        return new ModelTurn(message, java.util.List.of(), text);
    }
}
