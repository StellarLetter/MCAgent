package me.stellarletter.mcagent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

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
}
