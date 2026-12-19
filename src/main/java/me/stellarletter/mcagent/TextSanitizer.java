package me.stellarletter.mcagent;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Turns untrusted QQ/model text into bounded plain text before sending it to QQ. */
public final class TextSanitizer {
    /** Appended to the last part when a reply is longer than the QQ passive-reply budget allows. */
    public static final String TRUNCATED_MARKER = "…（后续内容过长，已省略）";
    private static final Pattern CONTROL = Pattern.compile("\\p{Cntrl}+");
    private static final Pattern SECTION_CODES = Pattern.compile("§.");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    private static final Pattern MENTION = Pattern.compile("<@[^>]{1,64}>");
    private static final Pattern URL = Pattern.compile("(?i)https?://\\S+");
    private static final String SENTENCE_ENDS = "。！？!?；;…\n";
    private static final String CLAUSE_ENDS = "，,、：: \t";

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

    /** Sanitizes a reply without applying a length limit. */
    public static String sanitizeReply(String raw) {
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
        return text;
    }

    public static String sanitizeReply(String raw, int maxCodePoints) {
        return truncateCodePoints(sanitizeReply(raw), maxCodePoints);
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

    /**
     * Splits already-sanitized text into at most {@code maxParts} QQ messages of at most
     * {@code maxCodePoints} code points each. Splits prefer sentence ends, then clause ends
     * or spaces, and only hard-cut when no boundary exists. Text beyond the last allowed
     * part is dropped and the final part ends with {@link #TRUNCATED_MARKER}.
     */
    public static List<String> splitReply(String text, int maxCodePoints, int maxParts) {
        List<String> parts = new ArrayList<>();
        if (text == null || text.isEmpty() || maxCodePoints <= 0 || maxParts <= 0) {
            return parts;
        }
        int total = text.codePointCount(0, text.length());
        int start = 0;
        while (start < total && parts.size() < maxParts) {
            if (total - start <= maxCodePoints) {
                String tail = text.substring(offsetOf(text, start)).trim();
                if (!tail.isEmpty()) {
                    parts.add(tail);
                }
                break;
            }
            if (parts.size() == maxParts - 1) {
                int budget = Math.max(1, maxCodePoints - codePointCount(TRUNCATED_MARKER));
                String tail = text.substring(offsetOf(text, start));
                String clipped = truncateCodePoints(tail, budget).stripTrailing();
                parts.add(clipped + TRUNCATED_MARKER);
                break;
            }
            int end = cutIndex(text, start, start + maxCodePoints);
            String part = text.substring(offsetOf(text, start), offsetOf(text, end)).trim();
            if (!part.isEmpty()) {
                parts.add(part);
            }
            start = end;
            while (start < total && Character.isWhitespace(text.codePointAt(offsetOf(text, start)))) {
                start++;
            }
        }
        return parts;
    }

    private static int cutIndex(String text, int start, int limit) {
        int min = start + Math.max(1, (limit - start) / 2);
        for (int i = limit; i > min; i--) {
            if (SENTENCE_ENDS.indexOf(codePointBefore(text, i)) >= 0) {
                return i;
            }
        }
        for (int i = limit; i > min; i--) {
            if (CLAUSE_ENDS.indexOf(codePointBefore(text, i)) >= 0) {
                return i;
            }
        }
        return limit;
    }

    private static int codePointBefore(String text, int codePointIndex) {
        return text.codePointBefore(offsetOf(text, codePointIndex));
    }

    private static int offsetOf(String text, int codePointIndex) {
        return text.offsetByCodePoints(0, codePointIndex);
    }

    private static int codePointCount(String text) {
        return text.codePointCount(0, text.length());
    }
}
