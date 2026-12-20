package me.stellarletter.mcagent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiFunction;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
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
    void modelSeparatedMarkdownMessagesAreSentAsSeparatePassiveReplies() {
        List<String> contents = new ArrayList<>();
        List<Integer> seqs = new ArrayList<>();
        AgentCore core = core((messages, tools, timeout) -> finalTurn("# 标题\n\n第一条\n---\n**第二条**"), null,
                (group, content, messageId, seq) -> {
                    contents.add(content);
                    seqs.add(seq);
                });

        core.handle(MESSAGE);

        assertEquals(List.of("# 标题\n\n第一条", "**第二条**"), contents);
        assertEquals(List.of(1, 2), seqs);
    }

    @Test
    void longReplyIsSentAsSeveralPassiveRepliesWithIncreasingSeq() {
        List<String> contents = new ArrayList<>();
        List<Integer> seqs = new ArrayList<>();
        String reply = "这是一句比较长的回答内容。".repeat(20);
        AgentCore core = core((messages, tools, timeout) -> finalTurn(reply), null,
                (group, content, messageId, seq) -> {
                    contents.add(content);
                    seqs.add(seq);
                });

        core.handle(MESSAGE);

        assertTrue(contents.size() > 1);
        assertEquals(reply, String.join("", contents));
        for (int i = 0; i < contents.size(); i++) {
            assertEquals(i + 1, seqs.get(i));
            assertTrue(contents.get(i).codePointCount(0, contents.get(i).length()) <= 160);
        }
    }

    @Test
    void replyBeyondFivePartsIsMarkedAsTruncated() {
        List<String> contents = new ArrayList<>();
        String reply = "简".repeat(900);
        AgentCore core = core((messages, tools, timeout) -> finalTurn(reply), null,
                (group, content, messageId, seq) -> contents.add(content));

        core.handle(MESSAGE);

        assertEquals(AgentCore.MAX_PASSIVE_REPLIES, contents.size());
        assertTrue(contents.get(contents.size() - 1).endsWith(TextSanitizer.TRUNCATED_MARKER));
    }

    @Test
    void separatorOnlyReplyGetsFallback() {
        AtomicReference<String> sent = new AtomicReference<>();
        AgentCore core = core((messages, tools, timeout) -> finalTurn("---"), null,
                (group, content, messageId, seq) -> sent.set(content));

        core.handle(MESSAGE);

        assertEquals(AgentCore.FALLBACK_REPLY, sent.get());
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

    @Test
    void unauthenticatedSudoIsRejectedBeforeTheModel() {
        AtomicBoolean modelCalled = new AtomicBoolean();
        AtomicReference<String> sent = new AtomicReference<>();
        AgentCore core = core((messages, tools, timeout) -> {
            modelCalled.set(true);
            return finalTurn("不应该调用模型");
        }, null, (group, content, messageId, seq) -> sent.set(content), (group, member) -> null);

        core.handle(new GroupAtMessage("message-sudo", "group-1", "member-1", "小明", "/sudo say hi"));

        assertFalse(modelCalled.get());
        assertTrue(sent.get().contains("不能使用 /sudo"));
    }

    @Test
    void unauthenticatedMessageGetsExplicitNotAuthenticatedPrompt() {
        List<List<JsonObject>> requests = new ArrayList<>();
        AgentCore core = core((messages, tools, timeout) -> {
            requests.add(snapshot(messages));
            return finalTurn("好的");
        }, null, (group, content, messageId, seq) -> {
        }, (group, member) -> null);

        core.handle(MESSAGE);

        assertEquals(1, requests.size());
        assertTrue(requests.get(0).stream().anyMatch(message -> "system".equals(message.get("role").getAsString())
                && message.get("content").getAsString().contains("尚未通过服务端控制台认证")));
        assertTrue(requests.get(0).stream().anyMatch(message -> "system".equals(message.get("role").getAsString())
                && message.get("content").getAsString().contains("未绑定 Minecraft 游戏账号")));
    }

    @Test
    void boundPlayersAreIncludedInIdentityNote() {
        List<List<JsonObject>> requests = new ArrayList<>();
        QQBindStore.Binding binding = new QQBindStore.Binding("group-1", "member-1", "小明",
                java.util.UUID.fromString("00000000-0000-0000-0000-00000000000a"), "Steve", 1L);
        AgentCore core = core((messages, tools, timeout) -> {
            requests.add(snapshot(messages));
            return finalTurn("好的");
        }, null, (group, content, messageId, seq) -> {
        }, (group, member) -> null, (group, member) -> List.of(binding));

        core.handle(MESSAGE);

        assertEquals(1, requests.size());
        assertTrue(requests.get(0).stream().anyMatch(message -> "system".equals(message.get("role").getAsString())
                && message.get("content").getAsString().contains("已绑定 Minecraft 游戏账号：「Steve」")));
        // Binding must never be presented as a permission grant.
        assertTrue(requests.get(0).stream().anyMatch(message -> "system".equals(message.get("role").getAsString())
                && message.get("content").getAsString().contains("不授予 OP、sudo 或任何游戏权限")));
    }

    @Test
    void authenticatedSudoStripsPrefixAndAddsServerContextNote() {
        List<List<JsonObject>> requests = new ArrayList<>();
        AgentCore core = core((messages, tools, timeout) -> {
            requests.add(snapshot(messages));
            return finalTurn("好的");
        }, null, (group, content, messageId, seq) -> {
        }, (group, member) -> QQAuthRole.OWNER);

        core.handle(new GroupAtMessage("message-sudo", "group-1", "member-1", "小明", "/sudo 把时间设为白天"));

        assertEquals(1, requests.size());
        List<JsonObject> messages = requests.get(0);
        assertTrue(messages.stream().anyMatch(message -> "system".equals(message.get("role").getAsString())
                && message.get("content").getAsString().contains("服主")));
        assertTrue(messages.stream().anyMatch(message -> "system".equals(message.get("role").getAsString())
                && message.get("content").getAsString().contains("本轮 sudo 授权=已使用")));
        JsonObject user = messages.get(messages.size() - 1);
        assertEquals("user", user.get("role").getAsString());
        assertTrue(user.get("content").getAsString().contains("把时间设为白天"));
        assertFalse(user.get("content").getAsString().contains("/sudo"));
    }

    @Test
    void gameAccountWithoutAuthenticatedBindingIsDeniedSudoBeforeTheModel() {
        AtomicBoolean modelCalled = new AtomicBoolean();
        AtomicReference<String> sent = new AtomicReference<>();
        AgentCore core = core((messages, tools, timeout) -> {
            modelCalled.set(true);
            return finalTurn("不应该调用模型");
        }, null, (group, content, messageId, seq) -> sent.set(content), (group, member) -> null);

        core.handle(new GroupAtMessage("game-sudo", AgentRequest.GAME_GROUP_ID,
                "00000000-0000-0000-0000-00000000000a", "Steve", "/sudo say hi"));

        assertFalse(modelCalled.get());
        assertTrue(sent.get().contains("游戏账号还没有绑定已认证的服主/管理员 QQ 账号"));
    }

    @Test
    void gameRoundUsesGameChannelNoteAndBoundRoleForSudo() {
        List<List<JsonObject>> requests = new ArrayList<>();
        AgentCore core = core((messages, tools, timeout) -> {
            requests.add(snapshot(messages));
            return finalTurn("好的");
        }, null, (group, content, messageId, seq) -> {
        }, (group, member) -> QQAuthRole.OWNER);

        core.handle(new GroupAtMessage("game-sudo", AgentRequest.GAME_GROUP_ID,
                "00000000-0000-0000-0000-00000000000a", "Steve", "/sudo 把时间设为白天"));

        assertEquals(1, requests.size());
        List<JsonObject> messages = requests.get(0);
        String system = messages.stream().filter(message -> "system".equals(message.get("role").getAsString()))
                .map(message -> message.get("content").getAsString())
                .findFirst().orElse("");
        assertTrue(system.contains("【游戏内聊天】"));
        assertTrue(system.contains("当前发言者是游戏内玩家「Steve」"));
        assertTrue(system.contains("该游戏账号绑定的 QQ 身份已通过服务端控制台认证为服主"));
        assertTrue(system.contains("本轮 sudo 授权=已使用"));
        assertFalse(system.contains("当前 QQ 发言者"));
        JsonObject user = messages.get(messages.size() - 1);
        assertEquals("user", user.get("role").getAsString());
        assertTrue(user.get("content").getAsString().contains("把时间设为白天"));
        assertFalse(user.get("content").getAsString().contains("/sudo"));
    }

    @Test
    void gameRoundWithoutBindingSaysNotBoundInsteadOfNotAuthenticatedAsQQ() {
        List<List<JsonObject>> requests = new ArrayList<>();
        AgentCore core = core((messages, tools, timeout) -> {
            requests.add(snapshot(messages));
            return finalTurn("好的");
        }, null, (group, content, messageId, seq) -> {
        }, (group, member) -> null, (group, member) -> List.of());

        core.handle(new GroupAtMessage("game-1", AgentRequest.GAME_GROUP_ID,
                "00000000-0000-0000-0000-00000000000a", "Steve", "你好"));

        String system = requests.get(0).get(0).get("content").getAsString();
        assertTrue(system.contains("该游戏账号未绑定已认证的服主/管理员 QQ 账号"));
        assertTrue(system.contains("该游戏账号未绑定 QQ 身份"));
        assertTrue(system.contains("【游戏内聊天】"));
    }

    @Test
    void imageAttachmentIsSentAsMultimodalUserContent() throws Exception {
        byte[] png = testPng();
        AttachmentProcessor processor = new AttachmentProcessor(new MCAgentConfig.Attachments(),
                (uri, maxBytes, timeout) -> png);
        List<List<JsonObject>> requests = new ArrayList<>();
        AgentCore core = core((messages, tools, timeout) -> {
            requests.add(snapshot(messages));
            return finalTurn("看到了");
        }, null, (group, content, messageId, seq) -> {
        }, (group, member) -> null, (group, member) -> List.of(), processor);

        core.handle(new GroupAtMessage("message-image", "group-1", "member-1", "小明", "看看这张", "",
                List.of(GroupAtMessage.Part.text("看看这张"),
                        GroupAtMessage.Part.attachment(new GroupAtMessage.Attachment("image/png",
                                "a.png", "https://multimedia.nt.qq.com.cn/a.png",
                                png.length, 16, 16)))));

        assertEquals(1, requests.size());
        JsonObject user = requests.get(0).get(requests.get(0).size() - 1);
        assertEquals("user", user.get("role").getAsString());
        JsonArray content = user.getAsJsonArray("content");
        assertNotNull(content);
        String text = content.get(0).getAsJsonObject().get("text").getAsString();
        assertTrue(text.contains("看看这张"));
        assertTrue(text.contains("[附件1：图片 a.png]"));
        boolean hasImage = false;
        for (JsonElement element : content) {
            JsonObject part = element.getAsJsonObject();
            if ("image_url".equals(part.get("type").getAsString())) {
                String url = part.getAsJsonObject("image_url").get("url").getAsString();
                assertTrue(url.startsWith("data:image/jpeg;base64,"));
                hasImage = true;
            }
        }
        assertTrue(hasImage);
    }

    @Test
    void proactiveRoundWithImageUsesMultimodalContent() throws Exception {
        byte[] png = testPng();
        AttachmentProcessor processor = new AttachmentProcessor(new MCAgentConfig.Attachments(),
                (uri, maxBytes, timeout) -> png);
        List<List<JsonObject>> requests = new ArrayList<>();
        AgentCore core = core((messages, tools, timeout) -> {
            requests.add(snapshot(messages));
            return finalTurn("");
        }, null, (group, content, messageId, seq) -> {
        }, (group, member) -> null, (group, member) -> List.of(), processor);

        core.handleProactive(new GroupAtMessage("message-image", "group-1", "member-1", "小明", "看看这张", "",
                List.of(GroupAtMessage.Part.text("看看这张"),
                        GroupAtMessage.Part.attachment(new GroupAtMessage.Attachment("image/png",
                                "a.png", "https://multimedia.nt.qq.com.cn/a.png",
                                png.length, 16, 16)))));

        assertEquals(1, requests.size());
        JsonObject user = requests.get(0).get(requests.get(0).size() - 1);
        assertEquals("user", user.get("role").getAsString());
        assertTrue(user.get("content").isJsonArray());
        assertTrue(requests.get(0).stream().anyMatch(message ->
                "system".equals(message.get("role").getAsString())
                        && message.get("content").getAsString().contains("【主动激活】")));
    }

    private static AgentCore core(AgentModel model, ToolInvoker invoker, ReplySender sender) {
        return core(model, invoker, sender, (group, member) -> null);
    }

    private static AgentCore core(AgentModel model, ToolInvoker invoker, ReplySender sender,
                                  BiFunction<String, String, QQAuthRole> authRoles) {
        return core(model, invoker, sender, authRoles, (group, member) -> List.of());
    }

    private static AgentCore core(AgentModel model, ToolInvoker invoker, ReplySender sender,
                                  BiFunction<String, String, QQAuthRole> authRoles,
                                  BiFunction<String, String, List<QQBindStore.Binding>> bindings) {
        return core(model, invoker, sender, authRoles, bindings, null);
    }

    private static AgentCore core(AgentModel model, ToolInvoker invoker, ReplySender sender,
                                  BiFunction<String, String, QQAuthRole> authRoles,
                                  BiFunction<String, String, List<QQBindStore.Binding>> bindings,
                                  AttachmentProcessor attachments) {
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
        MCAgentConfig.Agent policy = new MCAgentConfig.Agent();
        AgentLoop loop = new AgentLoop(model, registry,
                invoker == null ? (call, request) -> ToolResult.ok(new JsonObject()) : invoker,
                new ConversationStore(true, 8, 600, 256), policy,
                new MCAgentPrompts.Content("system test", "群友「{nickname}」说：{message}"));
        return new AgentCore(loop, sender, 1000, 160, authRoles, bindings, attachments);
    }

    private static byte[] testPng() throws Exception {
        BufferedImage image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(image, "png", output);
        return output.toByteArray();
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
        return new ModelTurn(message, java.util.List.of(), text);
    }
}
