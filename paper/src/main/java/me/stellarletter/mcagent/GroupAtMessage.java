package me.stellarletter.mcagent;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * One QQ group message (GROUP_AT_MESSAGE_CREATE or GROUP_MESSAGE_CREATE).
 * {@code content} is the plain text; {@code parts} keeps the text/attachment
 * order from QQ's {@code msg_elements} (or {@code content} plus top-level
 * {@code attachments} when no elements are present). Attachments are metadata
 * only: their bytes are never fetched here.
 *
 * <p>QQ now pushes group @-mentions as GROUP_MESSAGE_CREATE with
 * {@code mentions[].is_you=true}; {@code mentionsBot} records that flag and the
 * bot's own {@code <@...>} tag is removed from {@code content}.</p>
 */
public record GroupAtMessage(String id, String groupOpenId, String memberOpenId,
                             String nickname, String content, String timestamp,
                             List<Part> parts, boolean mentionsBot) {
    /** Hard bound for one event; real messages are far smaller. */
    static final int MAX_PARTS = 64;
    static final int MAX_ATTACHMENTS = 16;
    private static final int MAX_ELEMENT_DEPTH = 4;
    private static final Pattern MENTION_TAG = Pattern.compile("<@!?([^>\\s]+)>");

    public GroupAtMessage {
        content = content == null ? "" : content;
        parts = parts == null ? List.of() : List.copyOf(parts);
    }

    public GroupAtMessage(String id, String groupOpenId, String memberOpenId,
                          String nickname, String content, String timestamp,
                          List<Part> parts) {
        this(id, groupOpenId, memberOpenId, nickname, content, timestamp, parts, false);
    }

    public GroupAtMessage(String id, String groupOpenId, String memberOpenId,
                          String nickname, String content, String timestamp) {
        this(id, groupOpenId, memberOpenId, nickname, content, timestamp, partsForText(content));
    }

    public GroupAtMessage(String id, String groupOpenId, String memberOpenId,
                          String nickname, String content) {
        this(id, groupOpenId, memberOpenId, nickname, content, "");
    }

    /** One attachment entry from QQ's {@code attachments} array. */
    public record Attachment(String contentType, String filename, String url,
                             long size, int width, int height) {
        public Attachment {
            contentType = contentType == null ? "" : contentType;
            filename = filename == null ? "" : filename;
            url = url == null ? "" : url;
        }

        public String label() {
            String type = contentType.toLowerCase(Locale.ROOT);
            if (type.startsWith("image/")) {
                return "图片";
            }
            if (type.startsWith("video/")) {
                return "视频";
            }
            if (type.startsWith("voice")) {
                return "语音";
            }
            if (type.equals("file")) {
                return "文件";
            }
            return "附件";
        }
    }

    /** A text segment or an attachment, in message order. */
    public record Part(String text, Attachment attachment) {
        public Part {
            text = text == null ? "" : text;
        }

        public static Part text(String text) {
            return new Part(text, null);
        }

        public static Part attachment(Attachment attachment) {
            return new Part("", attachment);
        }
    }

    /** All attachments in message order (empty for text-only messages). */
    public List<Attachment> attachments() {
        List<Attachment> result = new ArrayList<>();
        for (Part part : parts) {
            if (part.attachment() != null) {
                result.add(part.attachment());
            }
        }
        return List.copyOf(result);
    }

    /** Plain text with one short marker per attachment; used for judging/storing/display. */
    public String displayText() {
        StringBuilder text = new StringBuilder();
        for (Part part : parts) {
            String piece = part.attachment() == null
                    ? part.text() : attachmentMarker(part.attachment());
            if (piece.isBlank()) {
                continue;
            }
            if (text.length() > 0) {
                text.append('\n');
            }
            text.append(piece);
        }
        return text.toString().trim();
    }

    public static String attachmentMarker(Attachment attachment) {
        String name = TextSanitizer.cleanInput(attachment.filename(), 80);
        if (name.isBlank()) {
            name = "未命名";
        }
        return "[附件：" + attachment.label() + " " + name + "]";
    }

    /** Returns null for malformed events or messages sent by another bot. */
    public static GroupAtMessage from(JsonObject d) {
        if (d == null) {
            return null;
        }
        String id = str(d, "id", "");
        String groupOpenId = str(d, "group_openid", "");
        if (id.isBlank() || groupOpenId.isBlank()) {
            return null;
        }

        JsonObject author = d.has("author") && d.get("author").isJsonObject()
                ? d.getAsJsonObject("author") : new JsonObject();
        if (author.has("bot") && !author.get("bot").isJsonNull()
                && author.get("bot").getAsBoolean()) {
            return null;
        }

        String memberOpenId = str(author, "member_openid", "");
        if (memberOpenId.isBlank()) {
            memberOpenId = str(author, "id", "");
        }
        String nickname = str(author, "member_nickname", "");
        if (nickname.isBlank()) {
            nickname = str(author, "username", "");
        }
        if (nickname.isBlank()) {
            nickname = "群友";
        }
        String timestamp = str(d, "timestamp", "");
        Set<String> botMentionIds = botMentionIds(d);

        List<Part> parts = buildParts(d, botMentionIds);
        StringBuilder text = new StringBuilder();
        for (Part part : parts) {
            if (part.attachment() == null && !part.text().isBlank()) {
                if (text.length() > 0) {
                    text.append('\n');
                }
                text.append(part.text());
            }
        }
        return new GroupAtMessage(id, groupOpenId, memberOpenId, nickname,
                text.toString().trim(), timestamp, parts, !botMentionIds.isEmpty());
    }

    /** OpenIDs of {@code mentions[]} entries whose {@code is_you} marks this bot. */
    private static Set<String> botMentionIds(JsonObject d) {
        JsonArray mentions = array(d, "mentions");
        if (mentions == null) {
            return Set.of();
        }
        Set<String> ids = new HashSet<>();
        for (JsonElement element : mentions) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject mention = element.getAsJsonObject();
            if (!"true".equalsIgnoreCase(str(mention, "is_you", ""))) {
                continue;
            }
            for (String key : List.of("member_openid", "id")) {
                String value = str(mention, key, "").trim();
                if (!value.isEmpty()) {
                    ids.add(value);
                }
            }
        }
        return ids;
    }

    /** Removes the bot's own mention tags while keeping tags for other members. */
    private static String stripBotMentions(String text, Set<String> botIds) {
        if (text.isEmpty() || botIds.isEmpty()) {
            return text;
        }
        Matcher matcher = MENTION_TAG.matcher(text);
        StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            String replacement = botIds.contains(matcher.group(1)) ? "" : matcher.group();
            matcher.appendReplacement(out, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(out);
        return out.toString().trim();
    }

    private static List<Part> buildParts(JsonObject d, Set<String> botIds) {
        List<Part> parts = new ArrayList<>();
        Set<String> seenUrls = new HashSet<>();
        JsonArray elements = array(d, "msg_elements");
        if (elements != null) {
            for (JsonElement element : elements) {
                if (element.isJsonObject()) {
                    collectElement(element.getAsJsonObject(), parts, seenUrls, 0, botIds);
                }
                if (parts.size() >= MAX_PARTS) {
                    break;
                }
            }
        }
        if (parts.isEmpty()) {
            String text = stripBotMentions(str(d, "content", ""), botIds);
            if (!text.isEmpty()) {
                parts.add(Part.text(text));
            }
        }
        // Top-level attachments are authoritative when elements do not carry them.
        for (Attachment attachment : readAttachments(d)) {
            addAttachment(parts, seenUrls, attachment);
            if (parts.size() >= MAX_PARTS) {
                break;
            }
        }
        return parts;
    }

    private static void collectElement(JsonObject element, List<Part> parts,
                                       Set<String> seenUrls, int depth, Set<String> botIds) {
        if (parts.size() >= MAX_PARTS) {
            return;
        }
        String text = stripBotMentions(str(element, "content", ""), botIds);
        if (!text.isEmpty()) {
            parts.add(Part.text(text));
        }
        for (Attachment attachment : readAttachments(element)) {
            addAttachment(parts, seenUrls, attachment);
            if (parts.size() >= MAX_PARTS) {
                return;
            }
        }
        JsonArray nested = array(element, "msg_elements");
        if (nested != null && depth < MAX_ELEMENT_DEPTH) {
            for (JsonElement child : nested) {
                if (child.isJsonObject()) {
                    collectElement(child.getAsJsonObject(), parts, seenUrls, depth + 1, botIds);
                }
                if (parts.size() >= MAX_PARTS) {
                    return;
                }
            }
        }
    }

    private static void addAttachment(List<Part> parts, Set<String> seenUrls, Attachment attachment) {
        if (parts.size() >= MAX_PARTS) {
            return;
        }
        if (!attachment.url().isBlank() && !seenUrls.add(attachment.url())) {
            return;
        }
        int count = 0;
        for (Part part : parts) {
            if (part.attachment() != null) {
                count++;
            }
        }
        if (count >= MAX_ATTACHMENTS) {
            return;
        }
        parts.add(Part.attachment(attachment));
    }

    private static List<Attachment> readAttachments(JsonObject object) {
        JsonArray array = array(object, "attachments");
        if (array == null) {
            return List.of();
        }
        List<Attachment> result = new ArrayList<>();
        for (JsonElement element : array) {
            if (result.size() >= MAX_ATTACHMENTS) {
                break;
            }
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject attachment = element.getAsJsonObject();
            String url = str(attachment, "url", "").trim();
            String contentType = str(attachment, "content_type", "").trim();
            String filename = str(attachment, "filename", "").trim();
            if (url.isEmpty() && filename.isEmpty()) {
                continue;
            }
            result.add(new Attachment(contentType, filename, url,
                    longValue(attachment, "size", 0L),
                    intValue(attachment, "width", 0),
                    intValue(attachment, "height", 0)));
        }
        return result;
    }

    private static List<Part> partsForText(String content) {
        if (content == null || content.isBlank()) {
            return List.of();
        }
        return List.of(Part.text(content));
    }

    private static JsonArray array(JsonObject object, String key) {
        JsonElement element = object.get(key);
        return element != null && element.isJsonArray() ? element.getAsJsonArray() : null;
    }

    private static long longValue(JsonObject object, String key, long fallback) {
        JsonElement element = object.get(key);
        if (element == null || element.isJsonNull()) {
            return fallback;
        }
        try {
            return element.getAsLong();
        } catch (RuntimeException ignored) {
            return fallback;
        }
    }

    private static int intValue(JsonObject object, String key, int fallback) {
        JsonElement element = object.get(key);
        if (element == null || element.isJsonNull()) {
            return fallback;
        }
        try {
            return element.getAsInt();
        } catch (RuntimeException ignored) {
            return fallback;
        }
    }

    static String str(JsonObject object, String key, String fallback) {
        JsonElement element = object.get(key);
        if (element == null || element.isJsonNull()) {
            return fallback;
        }
        try {
            return element.getAsString();
        } catch (RuntimeException ignored) {
            return fallback;
        }
    }
}
