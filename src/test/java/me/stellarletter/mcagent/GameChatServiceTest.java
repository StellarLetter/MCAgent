package me.stellarletter.mcagent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class GameChatServiceTest {
    private static final UUID PLAYER = UUID.fromString("00000000-0000-0000-0000-00000000000a");

    @Test
    void mentionMatchingIsCaseInsensitiveAndStripsEveryMention() {
        List<String> names = List.of("小助手", "MCAgent");

        assertEquals("你好", GameChatService.stripBotMention("@MCAgent 你好", names));
        assertEquals("请  你好", GameChatService.stripBotMention("请 @mcagent 你好", names));
        assertEquals("你好", GameChatService.stripBotMention("@小助手你好", names));
        assertEquals("", GameChatService.stripBotMention("@MCAgent", names));
        assertEquals("你好", GameChatService.stripBotMention("@MCAgent @MCAgent 你好", names));
        assertNull(GameChatService.stripBotMention("@MCAgent2 你好", names));
        assertNull(GameChatService.stripBotMention("今天天气不错", names));
    }

    @Test
    void atMentionIsDirectAndOtherChatIsFullMessage() {
        List<GroupAtMessage> direct = new ArrayList<>();
        List<GroupAtMessage> full = new ArrayList<>();
        GameChatService service = service(new RateLimiter(3, 6, 12), message -> {
            direct.add(message);
            return true;
        }, full::add);
        try {
            service.accept(PLAYER, "Steve", "@MCAgent 在线几个人？");
            service.accept(PLAYER, "Steve", "今天天气不错");

            assertEquals(1, direct.size());
            assertEquals("在线几个人？", direct.get(0).content());
            assertEquals(AgentRequest.GAME_GROUP_ID, direct.get(0).groupOpenId());
            assertEquals(PLAYER.toString(), direct.get(0).memberOpenId());
            assertEquals("Steve", direct.get(0).nickname());
            assertEquals(1, full.size());
            assertEquals("今天天气不错", full.get(0).content());
            assertEquals(AgentRequest.GAME_GROUP_ID, full.get(0).groupOpenId());
            GameChatService.Stats stats = service.stats();
            assertEquals(2, stats.received());
            assertEquals(1, stats.direct());
            assertEquals(1, stats.full());
        } finally {
            service.close();
        }
    }

    @Test
    void directRoundsShareThePerUserRateLimit() {
        List<GroupAtMessage> direct = new ArrayList<>();
        GameChatService service = service(new RateLimiter(3, 6, 12), message -> {
            direct.add(message);
            return true;
        }, message -> {
        });
        try {
            service.accept(PLAYER, "Steve", "@MCAgent 第一条");
            service.accept(PLAYER, "Steve", "@MCAgent 第二条");

            assertEquals(1, direct.size());
            assertEquals(1, service.stats().rateLimited());
            // Non-mention messages are full-channel messages and are not rate-limited at intake.
            service.accept(PLAYER, "Steve", "普通聊天");
            assertEquals(1, service.stats().full());
        } finally {
            service.close();
        }
    }

    @Test
    void sudoCommandUsesTheSameDirectPathWithThePrefixAndReportsQueueFailure() {
        List<GroupAtMessage> direct = new ArrayList<>();
        GameChatService service = service(new RateLimiter(0, 60, 120), message -> {
            direct.add(message);
            return true;
        }, message -> {
        });
        try {
            assertTrue(service.offerSudo(PLAYER, "Steve", " op Steve "));
            assertEquals(1, direct.size());
            assertEquals("/sudo op Steve", direct.get(0).content());
            assertFalse(service.offerSudo(PLAYER, "Steve", "   "));
        } finally {
            service.close();
        }

        GameChatService rejecting = service(new RateLimiter(0, 60, 120), message -> false, message -> {
        });
        try {
            assertFalse(rejecting.offerSudo(PLAYER, "Steve", "op Steve"));
            assertEquals(1, rejecting.stats().queueDropped());
        } finally {
            rejecting.close();
        }
    }

    private static GameChatService service(RateLimiter rateLimiter,
                                           java.util.function.Predicate<GroupAtMessage> direct,
                                           java.util.function.Consumer<GroupAtMessage> full) {
        return new GameChatService(List.of("MCAgent"), rateLimiter, direct, full);
    }
}
