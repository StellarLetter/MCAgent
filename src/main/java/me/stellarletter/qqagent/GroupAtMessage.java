package me.stellarletter.qqagent;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Subset of the QQ GROUP_AT_MESSAGE_CREATE event that this minimal agent needs.
 */
public record GroupAtMessage(String id, String groupOpenId, String memberOpenId,
                             String nickname, String content) {

    /** Returns null for malformed events or messages sent by another bot. */
    public static GroupAtMessage from(JsonObject d) {
        if (d == null) {
            return null;
        }
        String id = str(d, "id", "");
        String groupOpenId = str(d, "group_openid", "");
        String content = str(d, "content", "");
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
        return new GroupAtMessage(id, groupOpenId, memberOpenId, nickname, content.trim());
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
