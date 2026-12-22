package me.stellarletter.mcagent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class TextSanitizerTest {
    @Test
    void removesColorCodesAndUrls() {
        String result = TextSanitizer.sanitizeReply("§a你好\nhttps://example.com/path §r世界", 200);

        assertEquals("你好\n（链接已省略） 世界", result);
    }

    @Test
    void keepsMarkdownStructureAndLineBreaks() {
        String markdown = "# 标题\n\n- **加粗** 项\n  - *斜体* 项\n\n> 引用\n\n***";

        assertEquals(markdown, TextSanitizer.sanitizeReply(markdown));
    }

    @Test
    void markdownLinksKeepOnlyLabelsAndImagesAreOmitted() {
        String result = TextSanitizer.sanitizeReply(
                "看 [维基](https://example.com/wiki) 和 ![图](https://example.com/a.png) 以及 https://example.com");

        assertEquals("看 维基 和 （图片已省略） 以及 （链接已省略）", result);
    }

    @Test
    void modelSeparatorLineSplitsMessagesWithoutRuntimeRewriting() {
        List<String> parts = TextSanitizer.splitReply("第一条 **加粗**\n---\n第二条", 160, 5);

        assertEquals(List.of("第一条 **加粗**", "第二条"), parts);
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

    @Test
    void splitsLongReplyAtSentenceBoundariesWithoutLosingText() {
        String text = "第一句结束。第二句结束。第三句结束。第四句结束。";

        List<String> parts = TextSanitizer.splitReply(text, 12, 5);

        assertEquals(2, parts.size());
        assertEquals("第一句结束。第二句结束。", parts.get(0));
        assertEquals(text, String.join("", parts));
        for (String part : parts) {
            assertTrue(part.codePointCount(0, part.length()) <= 12, part);
        }
    }

    @Test
    void splitsByCodePointNeverSplitsSurrogatePairs() {
        String text = "😀".repeat(25);

        List<String> parts = TextSanitizer.splitReply(text, 10, 5);

        assertEquals(3, parts.size());
        assertEquals(text, String.join("", parts));
        for (String part : parts) {
            assertTrue(part.codePointCount(0, part.length()) <= 10, part);
        }
    }

    @Test
    void replyBeyondPartBudgetEndsWithVisibleMarker() {
        String text = "啊".repeat(500);

        List<String> parts = TextSanitizer.splitReply(text, 40, 3);

        assertEquals(3, parts.size());
        for (String part : parts) {
            assertTrue(part.codePointCount(0, part.length()) <= 40, part);
        }
        assertTrue(parts.get(2).endsWith(TextSanitizer.TRUNCATED_MARKER));
        assertFalse(parts.get(0).endsWith(TextSanitizer.TRUNCATED_MARKER));
    }
}
