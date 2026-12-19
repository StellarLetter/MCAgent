package me.stellarletter.mcagent;

import com.google.gson.JsonObject;

/** Description of one model-visible tool. inputSchema is a JSON Schema object. */
public record ToolSpec(String name, String description, JsonObject inputSchema, boolean readOnly) {
}
