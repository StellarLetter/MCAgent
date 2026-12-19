package me.stellarletter.mcagent;

import java.util.List;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/** Shared schema helpers for the workspace_* tools. */
final class WorkspaceToolSupport {
    private WorkspaceToolSupport() {
    }

    static ToolSpec spec(String name, String description, JsonObject properties,
                         List<String> requiredProperties, boolean readOnly) {
        JsonObject schema = new JsonObject();
        schema.addProperty("type", "object");
        JsonObject allProperties = new JsonObject();
        allProperties.add("scope", scopeProperty());
        for (Map.Entry<String, com.google.gson.JsonElement> entry : properties.entrySet()) {
            allProperties.add(entry.getKey(), entry.getValue());
        }
        schema.add("properties", allProperties);
        JsonArray required = new JsonArray();
        required.add("scope");
        for (String property : requiredProperties) {
            required.add(property);
        }
        schema.add("required", required);
        schema.addProperty("additionalProperties", false);
        return new ToolSpec(name, description, schema, readOnly);
    }

    static JsonObject pathProperty(String description) {
        JsonObject path = new JsonObject();
        path.addProperty("type", "string");
        path.addProperty("description", description);
        return path;
    }

    private static JsonObject scopeProperty() {
        JsonObject scope = new JsonObject();
        scope.addProperty("type", "string");
        scope.addProperty("description", "shared=共享工作区（所有会话可读写）；safe=安全工作区（仅服务端认证的服主/管理员）；"
                + "any=服务器目录内任意文件（仅本轮 sudo 授权时可用）");
        JsonArray values = new JsonArray();
        values.add("shared");
        values.add("safe");
        values.add("any");
        scope.add("enum", values);
        return scope;
    }
}
