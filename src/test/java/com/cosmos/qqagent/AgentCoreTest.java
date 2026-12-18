package com.cosmos.qqagent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

class AgentCoreTest {
    private static final GroupAtMessage MESSAGE =
            new GroupAtMessage("message-1", "group-1", "member-1", "小明", "在线几个人？");

    @Test
    void onlineCountQuestionGetsDeterministicCount() {
        AtomicReference<String> sent = new AtomicReference<>();
        AtomicReference<Integer> seq = new AtomicReference<>();
        ChatModel model = (nickname, content) -> LlmDecision.onlineCount();
        AgentCore core = new AgentCore(model, () -> 7,
                (group, content, messageId, messageSeq) -> {
                    sent.set(content);
                    seq.set(messageSeq);
                }, 1000, 160);

        core.handle(MESSAGE);

        assertEquals("当前在线 7 人。", sent.get());
        assertEquals(1, seq.get());
    }

    @Test
    void nonOnlineQuestionUsesModelDraft() {
        AtomicReference<String> sent = new AtomicReference<>();
        AtomicBoolean countRead = new AtomicBoolean(false);
        ChatModel model = (nickname, content) -> LlmDecision.reply("你好，我在。");
        AgentCore core = new AgentCore(model, () -> {
            countRead.set(true);
            return 3;
        }, (group, content, messageId, messageSeq) -> sent.set(content), 1000, 160);

        core.handle(new GroupAtMessage("m2", "g", "u", "小红", "你好呀"));

        assertEquals("你好，我在。", sent.get());
        assertFalse(countRead.get());
    }

    @Test
    void modelFailureGetsShortFallback() {
        AtomicReference<String> sent = new AtomicReference<>();
        ChatModel model = (nickname, content) -> {
            throw new IllegalStateException("model unavailable");
        };
        AgentCore core = new AgentCore(model, () -> 0,
                (group, content, messageId, messageSeq) -> sent.set(content), 1000, 160);

        core.handle(MESSAGE);

        assertEquals(AgentCore.FALLBACK_REPLY, sent.get());
    }

    @Test
    void replyIsSanitizedAndTruncated() {
        AtomicReference<String> sent = new AtomicReference<>();
        String longReply = "§a你好 https://example.invalid/path " + "啊".repeat(200);
        ChatModel model = (nickname, content) -> LlmDecision.reply(longReply);
        AgentCore core = new AgentCore(model, () -> 1,
                (group, content, messageId, messageSeq) -> sent.set(content), 1000, 20);

        core.handle(new GroupAtMessage("m3", "g", "u", "小明", "随便聊聊"));

        assertTrue(sent.get().codePointCount(0, sent.get().length()) <= 20);
        assertFalse(sent.get().contains("§"));
        assertFalse(sent.get().contains("https://"));
    }

    @Test
    void onlineCountFailureGetsFallback() {
        AtomicReference<String> sent = new AtomicReference<>();
        ChatModel model = (nickname, content) -> LlmDecision.onlineCount();
        AgentCore core = new AgentCore(model, () -> {
            throw new IllegalStateException("server stopped");
        }, (group, content, messageId, messageSeq) -> sent.set(content), 1000, 160);

        core.handle(MESSAGE);

        assertEquals(AgentCore.FALLBACK_REPLY, sent.get());
    }
}
