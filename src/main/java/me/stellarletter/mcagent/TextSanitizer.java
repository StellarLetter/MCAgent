package me.stellarletter.mcagent;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Turns untrusted QQ/model text into bounded QQ-safe text (Markdown subset) before sending it. */
public final class TextSanitizer {
    /** Appended to the last part when a reply is longer than the QQ passive-reply budget allows. */
    public static final String TRUNCATED_MARKER = "…（后续内容过长，已省略）";
    /** Standalone line the model puts between two QQ messages. */
    public static final String MESSAGE_SEPARATOR = "---";
    private static final Pattern CONTROL = Pattern.compile("[\\p{Cntrl}&&[^\\n\\t]]+");
    private static final Pattern SECTION_CODES = Pattern.compile("§.");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    private static final Pattern HORIZONTAL_SPACE = Pattern.compile("[ \\t]+");
    private static final Pattern MENTION = Pattern.compile("<@[^>]{1,64}>");
    private static final Pattern IMAGE_LINK = Pattern.compile("!\\[[^\\]]*\\]\\([^)]*\\)");
    private static final Pattern LINK = Pattern.compile("\\[([^\\]]+)\\]\\([^)]*\\)");
    private static final Pattern URL = Pattern.compile("(?i)https?://\\S+");
    private static final Pattern MESSAGE_SEPARATOR_LINE = Pattern.compile("(?m)^[ \\t]*---[ \\t]*$");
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

    /** Sanitizes a Markdown reply without applying a length limit; line breaks are kept. */
    public static String sanitizeReply(String raw) {
        if (raw == null) {
            return "";
        }
        String text = raw.replace("\r\n", "\n").replace('\r', '\n');
        text = CONTROL.matcher(text).replaceAll(" ");
        text = SECTION_CODES.matcher(text).replaceAll(" ");
        text = text.replace('§', ' ');
        text = MENTION.matcher(text).replaceAll(" ");
        // QQ rejects messages containing an unregistered URL (40054010).
        text = IMAGE_LINK.matcher(text).replaceAll("（图片已省略）");
        text = LINK.matcher(text).replaceAll("$1");
        text = URL.matcher(text).replaceAll("（链接已省略）");
        return normalizeLines(text);
    }

    public static String sanitizeReply(String raw, int maxCodePoints) {
        return truncateCodePoints(sanitizeReply(raw), maxCodePoints);
    }

    private static String normalizeLines(String text) {
        StringBuilder out = new StringBuilder();
        boolean previousBlank = false;
        for (String line : text.split("\n", -1)) {
            String cleaned = collapseInlineSpace(line.stripTrailing());
            if (cleaned.isBlank()) {
                if (!previousBlank && out.length() > 0) {
                    out.append('\n');
                }
                previousBlank = true;
                continue;
            }
            if (out.length() > 0) {
                out.append('\n');
            }
            out.append(cleaned);
            previousBlank = false;
        }
        return out.toString().strip();
    }

    /** Keeps leading indentation (Markdown nested lists) but collapses inline space runs. */
    private static String collapseInlineSpace(String line) {
        int indent = 0;
        while (indent < line.length() && Character.isWhitespace(line.charAt(indent))) {
            indent++;
        }
        return line.substring(0, indent) + HORIZONTAL_SPACE.matcher(line.substring(indent)).replaceAll(" ");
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
     * Splits sanitized Markdown into QQ messages. The model decides the message boundaries
     * with a standalone {@code ---} line; those boundaries are kept as-is. A message that is
     * still longer than {@code maxCodePoints} falls back to sentence/clause boundaries and
     * finally a hard cut. At most {@code maxParts} messages are returned; text beyond the last
     * allowed part is dropped and that part ends with {@link #TRUNCATED_MARKER}.
     */
    public static List<String> splitReply(String text, int maxCodePoints, int maxParts) {
        if (text == null || text.isEmpty() || maxCodePoints <= 0 || maxParts <= 0) {
            return new ArrayList<>();
        }
        List<String> chunks = new ArrayList<>();
        for (String message : splitModelMessages(text)) {
            splitLength(message, maxCodePoints, chunks);
        }
        if (chunks.size() <= maxParts) {
            return chunks;
        }
        List<String> parts = new ArrayList<>(chunks.subList(0, maxParts - 1));
        int budget = Math.max(1, maxCodePoints - codePointCount(TRUNCATED_MARKER));
        parts.add(truncateCodePoints(chunks.get(maxParts - 1), budget).stripTrailing() + TRUNCATED_MARKER);
        return parts;
    }

    private static List<String> splitModelMessages(String text) {
        List<String> messages = new ArrayList<>();
        for (String raw : MESSAGE_SEPARATOR_LINE.split(text, -1)) {
            String message = raw.strip();
            if (!message.isEmpty()) {
                messages.add(message);
            }
        }
        return messages;
    }

    private static void splitLength(String text, int maxCodePoints, List<String> parts) {
        int total = codePointCount(text);
        int start = 0;
        while (start < total) {
            if (total - start <= maxCodePoints) {
                String tail = text.substring(offsetOf(text, start)).strip();
                if (!tail.isEmpty()) {
                    parts.add(tail);
                }
                return;
            }
            int end = cutIndex(text, start, start + maxCodePoints);
            String part = text.substring(offsetOf(text, start), offsetOf(text, end)).strip();
            if (!part.isEmpty()) {
                parts.add(part);
            }
            start = end;
            while (start < total && Character.isWhitespace(text.codePointAt(offsetOf(text, start)))) {
                start++;
            }
        }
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
