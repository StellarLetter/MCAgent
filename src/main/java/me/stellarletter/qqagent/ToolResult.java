package me.stellarletter.qqagent;

import com.google.gson.JsonObject;

/** Bounded result passed back to the model as a role:"tool" message. */
public record ToolResult(boolean ok, JsonObject data, String error) {
    public static ToolResult ok(JsonObject data) {
        return new ToolResult(true, data == null ? new JsonObject() : data, null);
    }

    public static ToolResult error(String message) {
        return new ToolResult(false, null, message == null || message.isBlank() ? "unknown error" : message);
    }

    public String toJson() {
        JsonObject root = new JsonObject();
        root.addProperty("ok", ok);
        if (ok) {
            root.add("data", data == null ? new JsonObject() : data);
        } else {
            root.addProperty("error", error == null ? "unknown error" : error);
        }
        return root.toString();
    }
}
