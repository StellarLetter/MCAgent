package me.stellarletter.mcagent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

class GroupAtMessageTest {
    @Test
    void parsesGroupAtEventSubset() {
        JsonObject d = JsonParser.parseString("""
                {
                  "id": "ROBOT1.0_msg",
                  "group_openid": "GROUP_OPENID",
                  "content": " 在线几个人？ ",
                  "timestamp": "2026-12-20T00:00:00+08:00",
                  "author": {
                    "member_openid": "MEMBER_OPENID",
                    "member_nickname": "小明",
                    "bot": false
                  }
                }
                """).getAsJsonObject();

        GroupAtMessage message = GroupAtMessage.from(d);

        assertEquals("ROBOT1.0_msg", message.id());
        assertEquals("GROUP_OPENID", message.groupOpenId());
        assertEquals("MEMBER_OPENID", message.memberOpenId());
        assertEquals("小明", message.nickname());
        assertEquals("在线几个人？", message.content());
        assertEquals("2026-12-20T00:00:00+08:00", message.timestamp());
    }

    @Test
    void ignoresMessagesFromBots() {
        JsonObject d = JsonParser.parseString("""
                {
                  "id": "m",
                  "group_openid": "g",
                  "content": "hello",
                  "author": {"member_openid": "u", "bot": true}
                }
                """).getAsJsonObject();

        assertNull(GroupAtMessage.from(d));
    }

    @Test
    void fallsBackToUsernameAndRequiresIds() {
        JsonObject d = JsonParser.parseString("""
                {
                  "id": "m",
                  "group_openid": "g",
                  "content": "hello",
                  "author": {"member_openid": "u", "username": "阿明"}
                }
                """).getAsJsonObject();
        assertEquals("阿明", GroupAtMessage.from(d).nickname());

        JsonObject noId = JsonParser.parseString("""
                {"group_openid":"g","content":"x","author":{"member_openid":"u"}}
                """).getAsJsonObject();
        assertNull(GroupAtMessage.from(noId));
    }

    @Test
    void parsesAttachmentsWithTextInOrder() {
        JsonObject d = JsonParser.parseString("""
                {
                  "id": "m1",
                  "group_openid": "g1",
                  "content": " 看看这两张 ",
                  "attachments": [
                    {"content_type":"image/png","filename":"a.png",
                     "url":"https://multimedia.nt.qq.com.cn/a.png","size":123,"width":100,"height":50},
                    {"content_type":"file","filename":"b.txt",
                     "url":"https://multimedia.nt.qq.com.cn/b.txt","size":456}
                  ],
                  "author": {"member_openid": "u1", "member_nickname": "小明"}
                }
                """).getAsJsonObject();

        GroupAtMessage message = GroupAtMessage.from(d);

        assertEquals("看看这两张", message.content());
        assertEquals(3, message.parts().size());
        assertNull(message.parts().get(0).attachment());
        assertEquals("a.png", message.parts().get(1).attachment().filename());
        assertEquals(2, message.attachments().size());
        assertEquals(123L, message.attachments().get(0).size());
        assertEquals(100, message.attachments().get(0).width());
        assertEquals(50, message.attachments().get(0).height());
        assertTrue(message.displayText().contains("[附件：图片 a.png]"));
        assertTrue(message.displayText().contains("[附件：文件 b.txt]"));
    }

    @Test
    void parsesMessageElementsInOrderAndDedupesAttachments() {
        JsonObject d = JsonParser.parseString("""
                {
                  "id": "m1",
                  "group_openid": "g1",
                  "content": " ",
                  "attachments": [
                    {"content_type":"image/jpeg","filename":"c.jpg",
                     "url":"https://multimedia.nt.qq.com.cn/c.jpg","size":3}
                  ],
                  "msg_elements": [
                    {"content":"第一段","attachments":[
                      {"content_type":"image/png","filename":"a.png",
                       "url":"https://multimedia.nt.qq.com.cn/a.png","size":1}
                    ]},
                    {"content":"第二段","msg_elements":[
                      {"content":"嵌套","attachments":[
                        {"content_type":"image/png","filename":"b.png",
                         "url":"https://multimedia.nt.qq.com.cn/b.png","size":2},
                        {"content_type":"image/png","filename":"a-again.png",
                         "url":"https://multimedia.nt.qq.com.cn/a.png","size":1}
                      ]}
                    ]}
                  ],
                  "author": {"member_openid": "u1"}
                }
                """).getAsJsonObject();

        GroupAtMessage message = GroupAtMessage.from(d);

        assertEquals("第一段\n第二段\n嵌套", message.content());
        List<String> names = message.attachments().stream()
                .map(GroupAtMessage.Attachment::filename).toList();
        assertEquals(List.of("a.png", "b.png", "c.jpg"), names);
        assertEquals(6, message.parts().size());
        assertEquals("第一段", message.parts().get(0).text());
        assertEquals("a.png", message.parts().get(1).attachment().filename());
        assertEquals("第二段", message.parts().get(2).text());
        assertEquals("嵌套", message.parts().get(3).text());
        assertEquals("b.png", message.parts().get(4).attachment().filename());
        assertEquals("c.jpg", message.parts().get(5).attachment().filename());
    }

    @Test
    void attachmentOnlyMessageKeepsEmptyContentButDisplaysMarker() {
        JsonObject d = JsonParser.parseString("""
                {
                  "id": "m1",
                  "group_openid": "g1",
                  "content": "",
                  "attachments": [
                    {"content_type":"image/png","filename":"x.png",
                     "url":"https://multimedia.nt.qq.com.cn/x.png","size":1}
                  ],
                  "author": {"member_openid": "u1"}
                }
                """).getAsJsonObject();

        GroupAtMessage message = GroupAtMessage.from(d);

        assertEquals("", message.content());
        assertEquals(1, message.parts().size());
        assertEquals("x.png", message.attachments().get(0).filename());
        assertEquals("[附件：图片 x.png]", message.displayText());
    }

    @Test
    void groupMessageMarksBotMentionAndStripsOnlyItsTag() {
        JsonObject d = JsonParser.parseString("""
                {
                  "id": "m2",
                  "group_openid": "g1",
                  "content": " <@!BOT_OPENID> 你好 <@OTHER_MEMBER> ",
                  "mentions": [
                    {"id": "BOT_OPENID", "member_openid": "BOT_MEMBER", "is_you": true, "scope": "single"},
                    {"id": "OTHER_MEMBER", "is_you": false, "scope": "single"}
                  ],
                  "author": {"member_openid": "u1", "member_nickname": "小明"}
                }
                """).getAsJsonObject();

        GroupAtMessage message = GroupAtMessage.from(d);

        assertTrue(message.mentionsBot());
        assertEquals("你好 <@OTHER_MEMBER>", message.content());
    }

    @Test
    void groupMessageMentioningOnlyMembersDoesNotSetMentionsBot() {
        JsonObject d = JsonParser.parseString("""
                {
                  "id": "m3",
                  "group_openid": "g1",
                  "content": "MCAgent 在吗 <@OTHER_MEMBER>",
                  "mentions": [
                    {"id": "OTHER_MEMBER", "is_you": false, "scope": "single"}
                  ],
                  "author": {"member_openid": "u1", "member_nickname": "小明"}
                }
                """).getAsJsonObject();

        GroupAtMessage message = GroupAtMessage.from(d);

        assertFalse(message.mentionsBot());
        assertEquals("MCAgent 在吗 <@OTHER_MEMBER>", message.content());
    }

    @Test
    void mentionOnlyTagBecomesEmptyContentWhenItIsTheBot() {
        JsonObject d = JsonParser.parseString("""
                {
                  "id": "m4",
                  "group_openid": "g1",
                  "content": "<@BOT_OPENID>",
                  "mentions": [{"id": "BOT_OPENID", "is_you": true, "scope": "single"}],
                  "author": {"member_openid": "u1"}
                }
                """).getAsJsonObject();

        GroupAtMessage message = GroupAtMessage.from(d);

        assertTrue(message.mentionsBot());
        assertEquals("", message.content());
        assertTrue(message.parts().isEmpty());
    }
}
