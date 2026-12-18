package me.stellarletter.qqagent;

import java.util.regex.Pattern;

/** Turns untrusted QQ/model text into bounded plain text before sending it to QQ. */
public final class TextSanitizer {
    private static final Pattern CONTROL = Pattern.compile("\\p{Cntrl}+");
    private static final Pattern SECTION_CODES = Pattern.compile("§.");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    private static final Pattern MENTION = Pattern.compile("<@[^>]{1,64}>");
    private static final Pattern URL = Pattern.compile("(?i)https?://\\S+");

    private TextSanitizer() {
    }

    public static String cleanInput(String raw, int maxCodePoints) {
        if (raw == null) {
            return "";
        }
        String text = CONTROL.matcher(raw).replaceAll(" ");
        text = SECTION_CODES.matcher(text).replaceAll(" ");
        text = text.replace('§', ' ');
        text = WHITESPACE.matcher(text).replaceAll(" ").trim();
        return truncateCodePoints(text, maxCodePoints);
    }

    public static String sanitizeReply(String raw, int maxCodePoints) {
        if (raw == null) {
            return "";
        }
        String text = CONTROL.matcher(raw).replaceAll(" ");
        text = SECTION_CODES.matcher(text).replaceAll(" ");
        text = text.replace('§', ' ');
        text = MENTION.matcher(text).replaceAll(" ");
        // QQ may reject messages containing an unregistered URL (40054010).
        text = URL.matcher(text).replaceAll("（链接已省略）");
        text = WHITESPACE.matcher(text).replaceAll(" ").trim();
        return truncateCodePoints(text, maxCodePoints);
    }

    public static String truncateCodePoints(String text, int maxCodePoints) {
        if (text == null || maxCodePoints <= 0) {
            return "";
        }
        int count = text.codePointCount(0, text.length());
        if (count <= maxCodePoints) {
            return text;
        }
        int end = text.offsetByCodePoints(0, maxCodePoints);
        return text.substring(0, end);
    }
}
