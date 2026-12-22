package me.stellarletter.mcagent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.google.gson.JsonObject;

class GroupActivationServiceTest {
    @Test
    void mentionJudgeActivatesOnlyMatchingNewMessages(@TempDir Path dir) {
        GroupMessageStore store = new GroupMessageStore(dir, 10);
        List<List<JsonObject>> requests = new ArrayList<>();
        AgentModel judge = (messages, tools, timeout) -> {
            assertTrue(tools.isEmpty());
            requests.add(snapshot(messages));
            return finalTurn("{\"ids\":[\"m1\",\"unknown\"]}");
        };
        List<GroupAtMessage> activated = new ArrayList<>();
        GroupActivationService service = service(store, judge, id -> false, activated, activation(0));
        try {
            service.accept(msg("m1", "g1", "MCAgent 在吗？"));
            service.accept(msg("m2", "g1", "今天天气不错"));
            service.flush();

            assertEquals(List.of("m1"), activated.stream().map(GroupAtMessage::id).toList());
            GroupActivationService.Stats stats = service.stats();
            assertEquals(2, stats.received());
            assertEquals(2, stats.stored());
            assertEquals(1, stats.judgeCalls());
            assertEquals(1, stats.triggered());
            assertEquals(0, stats.judgeFailures());
            assertEquals(1, requests.size());
            String system = requests.get(0).get(0).get("content").getAsString();
            assertTrue(system.contains("MCAgent"));
            String user = requests.get(0).get(1).get("content").getAsString();
            assertTrue(user.contains("\"id\":\"m1\""));
            assertTrue(user.contains("\"id\":\"m2\""));
            assertTrue(user.contains("\"new\":true"));
        } finally {
            service.close();
        }
    }

    @Test
    void messageAlreadyHandledAsAtIsStoredButNotJudged(@TempDir Path dir) {
        GroupMessageStore store = new GroupMessageStore(dir, 10);
        AtomicInteger calls = new AtomicInteger();
        AgentModel judge = (messages, tools, timeout) -> {
            calls.incrementAndGet();
            return finalTurn("{\"ids\":[\"m1\"]}");
        };
        List<GroupAtMessage> activated = new ArrayList<>();
        GroupActivationService service = service(store, judge, id -> id.equals("m1"), activated, activation(0));
        try {
            service.accept(msg("m1", "g1", "MCAgent hi"));
            service.flush();

            assertEquals(0, calls.get());
            assertTrue(activated.isEmpty());
            assertEquals(1, store.recent("g1", 10).size());
        } finally {
            service.close();
        }
    }

    @Test
    void groupCooldownAllowsOnlyOneActivationPerWindow(@TempDir Path dir) {
        GroupMessageStore store = new GroupMessageStore(dir, 10);
        AgentModel judge = (messages, tools, timeout) -> finalTurn("{\"ids\":[\"m1\",\"m2\"]}");
        List<GroupAtMessage> activated = new ArrayList<>();
        GroupActivationService service = service(store, judge, id -> false, activated, activation(60));
        try {
            service.accept(msg("m1", "g1", "MCAgent 第一条"));
            service.accept(msg("m2", "g1", "MCAgent 第二条"));
            service.flush();

            assertEquals(1, activated.size());
            assertEquals(1, service.stats().triggered());
        } finally {
            service.close();
        }
    }

    @Test
    void idsFromContextOnlyAreIgnored(@TempDir Path dir) {
        GroupMessageStore store = new GroupMessageStore(dir, 10);
        AgentModel judge = (messages, tools, timeout) -> finalTurn("{\"ids\":[\"m0\"]}");
        List<GroupAtMessage> activated = new ArrayList<>();
        GroupActivationService service = service(store, judge, id -> id.equals("m0"), activated, activation(0));
        try {
            service.accept(msg("m0", "g1", "MCAgent 旧消息"));
            service.accept(msg("m1", "g1", "普通聊天"));
            service.flush();

            assertTrue(activated.isEmpty());
            assertEquals(0, service.stats().triggered());
        } finally {
            service.close();
        }
    }

    @Test
    void judgeFailureNeverActivates(@TempDir Path dir) {
        GroupMessageStore store = new GroupMessageStore(dir, 10);
        AgentModel judge = (messages, tools, timeout) -> {
            throw new IllegalStateException("model offline");
        };
        List<GroupAtMessage> activated = new ArrayList<>();
        GroupActivationService service = service(store, judge, id -> false, activated, activation(0));
        try {
            service.accept(msg("m1", "g1", "MCAgent 在吗"));
            service.flush();

            assertTrue(activated.isEmpty());
            assertEquals(1, service.stats().judgeFailures());
            assertEquals(0, service.stats().triggered());
        } finally {
            service.close();
        }
    }

    @Test
    void gameChannelJudgePromptDescribesGameChat(@TempDir Path dir) {
        GroupMessageStore store = new GroupMessageStore(dir, 10, "game-messages");
        List<List<JsonObject>> requests = new ArrayList<>();
        AgentModel judge = (messages, tools, timeout) -> {
            requests.add(snapshot(messages));
            return finalTurn("{\"ids\":[]}");
        };
        MCAgentConfig.Llm llm = new MCAgentConfig.Llm();
        llm.timeoutSeconds = 5;
        GroupActivationService service = new GroupActivationService(llm, activation(0), store, judge,
                id -> false, message -> true, List.of("小助手"), true);
        try {
            service.accept(msg("m1", AgentRequest.GAME_GROUP_ID, "今天天气不错"));
            service.flush();

            String system = requests.get(0).get(0).get("content").getAsString();
            assertTrue(system.contains("Minecraft 游戏内聊天"));
            assertTrue(system.contains("小助手"));
            assertTrue(system.contains("@"));
        } finally {
            service.close();
        }
    }

    @Test
    void attachmentOnlyMessageIsJudgedWithMarker(@TempDir Path dir) {
        GroupMessageStore store = new GroupMessageStore(dir, 10);
        List<List<JsonObject>> requests = new ArrayList<>();
        AgentModel judge = (messages, tools, timeout) -> {
            requests.add(snapshot(messages));
            return finalTurn("{\"ids\":[\"m-att\"]}");
        };
        List<GroupAtMessage> activated = new ArrayList<>();
        GroupActivationService service = service(store, judge, id -> false, activated, activation(0));
        try {
            GroupAtMessage message = new GroupAtMessage("m-att", "g1", "member-m-att", "群友", "", "",
                    List.of(GroupAtMessage.Part.text("看看"),
                            GroupAtMessage.Part.attachment(new GroupAtMessage.Attachment("image/png",
                                    "photo.png", "https://multimedia.nt.qq.com.cn/photo.png",
                                    1, 10, 10))));
            service.accept(message);
            service.flush();

            assertEquals(List.of("m-att"), activated.stream().map(GroupAtMessage::id).toList());
            String user = requests.get(0).get(1).get("content").getAsString();
            assertTrue(user.contains("[附件：图片 photo.png]"));
            assertTrue(store.recent("g1", 10).get(0).content().contains("[附件：图片 photo.png]"));
        } finally {
            service.close();
        }
    }

    @Test
    void parsesLenientJudgeOutput() {
        assertEquals(Set.of("a", "b"), GroupActivationService.parseIds("{\"ids\":[\"a\",\"b\"]}"));
        assertEquals(Set.of("a"), GroupActivationService.parseIds("```json\n{\"ids\":[\"a\"]}\n```"));
        assertEquals(Set.of("a"), GroupActivationService.parseIds("结果：{\"ids\":[\"a\"]} 完"));
        assertEquals(Set.of(), GroupActivationService.parseIds("{\"ids\":[]}"));
        assertNull(GroupActivationService.parseIds("not json"));
        assertNull(GroupActivationService.parseIds("{\"x\":1}"));
    }

    private static GroupActivationService service(GroupMessageStore store, AgentModel judge,
                                                  Predicate<String> handledAsAt,
                                                  List<GroupAtMessage> activated,
                                                  MCAgentConfig.GroupMessages.Activation activation) {
        MCAgentConfig.Llm llm = new MCAgentConfig.Llm();
        llm.timeoutSeconds = 5;
        return new GroupActivationService(llm, activation, store, judge, handledAsAt, message -> {
            activated.add(message);
            return true;
        }, List.of("MCAgent"), false);
    }

    private static MCAgentConfig.GroupMessages.Activation activation(int cooldownSeconds) {
        MCAgentConfig.GroupMessages.Activation activation = new MCAgentConfig.GroupMessages.Activation();
        activation.enabled = true;
        activation.batchSeconds = 3600;
        activation.cooldownSeconds = cooldownSeconds;
        return activation;
    }

    private static GroupAtMessage msg(String id, String group, String content) {
        return new GroupAtMessage(id, group, "member-" + id, "群友", content);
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
}
