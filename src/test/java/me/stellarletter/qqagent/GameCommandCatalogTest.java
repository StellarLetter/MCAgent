package me.stellarletter.qqagent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.google.gson.Gson;
import com.google.gson.JsonObject;

class GameCommandCatalogTest {
    private static final String CONFIG = """
            {
              "commands": [
                {
                  "id": "list",
                  "description": "列出在线玩家",
                  "command": "list"
                },
                {
                  "id": "say",
                  "description": "向全服广播消息",
                  "command": "say {message}",
                  "arguments": {
                    "message": {
                      "description": "广播内容",
                      "type": "string",
                      "minLength": 1,
                      "maxLength": 20,
                      "pattern": ".*"
                    }
                  }
                },
                {
                  "id": "timeout",
                  "description": "设置超时",
                  "command": "test {seconds}",
                  "arguments": {
                    "seconds": {
                      "description": "秒数",
                      "type": "integer",
                      "min": 1,
                      "max": 10
                    }
                  }
                }
              ]
            }
            """;

    @Test
    void rendersFixedAndArgumentCommands() {
        GameCommandCatalog catalog = catalog(CONFIG);
        assertEquals("list", catalog.render("list", new JsonObject()));

        JsonObject args = new JsonObject();
        args.addProperty("message", "hello");
        assertEquals("say hello", catalog.render("say", args));

        args = new JsonObject();
        args.addProperty("seconds", 5);
        assertEquals("test 5", catalog.render("timeout", args));

        String description = catalog.describeForModel();
        assertTrue(description.contains("list"));
        assertTrue(description.contains("向全服广播消息"));
        assertTrue(description.contains("message"));
        assertTrue(description.contains("seconds"));
    }

    @Test
    void rejectsUnknownCommandAndMissingOrUnexpectedArguments() {
        GameCommandCatalog catalog = catalog(CONFIG);
        assertThrows(IllegalArgumentException.class, () -> catalog.render("other", new JsonObject()));
        assertThrows(IllegalArgumentException.class, () -> catalog.render("say", new JsonObject()));

        JsonObject extra = new JsonObject();
        extra.addProperty("message", "hello");
        extra.addProperty("other", 1);
        assertThrows(IllegalArgumentException.class, () -> catalog.render("say", extra));
    }

    @Test
    void rejectsControlCharactersQuotesBackslashesAndOutOfRangeValues() {
        GameCommandCatalog catalog = catalog(CONFIG);

        for (String bad : new String[]{"a\nb", "a\"b", "a\\b", "123456789012345678901"}) {
            JsonObject args = new JsonObject();
            args.addProperty("message", bad);
            assertThrows(IllegalArgumentException.class, () -> catalog.render("say", args));
        }

        JsonObject tooLarge = new JsonObject();
        tooLarge.addProperty("seconds", 11);
        assertThrows(IllegalArgumentException.class, () -> catalog.render("timeout", tooLarge));
    }

    @Test
    void catalogRejectsUnsafeTemplatesAndDuplicates() {
        assertThrows(IllegalArgumentException.class, () -> catalog("""
                {"commands":[{"id":"x","description":"x","command":"{root} run","arguments":{"root":{"type":"string"}}}]}
                """));
        assertThrows(IllegalArgumentException.class, () -> catalog("""
                {"commands":[{"id":"x","description":"x","command":"say {message}"}]}
                """));
        assertThrows(IllegalArgumentException.class, () -> catalog("""
                {"commands":[{"id":"x","description":"x","command":"list"},
                             {"id":"x","description":"duplicate","command":"list"}]}
                """));
    }

    @Test
    void preservesWorldEditDoubleSlashCommands() {
        GameCommandCatalog catalog = catalog("""
                {"commands":[{"id":"weset","description":"设置方块","command":"//set stone"},
                             {"id":"slashlist","description":"列表","command":"/list"}]}
                """);
        assertEquals("//set stone", catalog.render("weset", new JsonObject()));
        assertEquals("list", catalog.render("slashlist", new JsonObject()));
    }

    private static GameCommandCatalog catalog(String json) {
        QQAgentConfig.GameCommands config = new Gson().fromJson(json, QQAgentConfig.GameCommands.class);
        return new GameCommandCatalog(config);
    }
}
