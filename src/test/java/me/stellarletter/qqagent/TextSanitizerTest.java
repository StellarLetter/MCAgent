package me.stellarletter.qqagent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.Test;

class TextSanitizerTest {
    @Test
    void removesColorCodesAndUrls() {
        String result = TextSanitizer.sanitizeReply("§a你好\nhttps://example.com/path §r世界", 200);

        assertEquals("你好 （链接已省略） 世界", result);
    }

    @Test
    void truncatesByUnicodeCodePointNotUtf16Unit() {
        String result = TextSanitizer.truncateCodePoints("😀😀😀", 2);

        assertEquals("😀😀", result);
        assertEquals(2, result.codePointCount(0, result.length()));
    }

    @Test
    void removesMentionMarkup() {
        String result = TextSanitizer.sanitizeReply("你好 <@ABCDEF123456>", 200);

        assertEquals("你好", result);
        assertFalse(result.contains("<@"));
    }

    @Test
    void collapsesControlCharacters() {
        String result = TextSanitizer.cleanInput("  hello\tworld\r\n  ", 200);

        assertEquals("hello world", result);
    }
}
