package me.stellarletter.qqagent;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/**
 * Deletes one memory the current speaker is allowed to edit: their own user
 * memory, or (for authenticated owner/admin) a group memory.
 */
public final class MemoryForgetTool implements AgentTool {
    private final MemoryStore store;

    public MemoryForgetTool(MemoryStore store) {
        this.store = store;
    }

    @Override
    public ToolSpec spec() {
        JsonObject schema = new JsonObject();
        schema.addProperty("type", "object");
        JsonObject properties = new JsonObject();

        JsonObject id = new JsonObject();
        id.addProperty("type", "string");
        id.addProperty("description", "要删除的记忆 id（先用 memory_search 查找）");
        properties.add("id", id);

        schema.add("properties", properties);
        JsonArray required = new JsonArray();
        required.add("id");
        schema.add("required", required);
        schema.addProperty("additionalProperties", false);
        return new ToolSpec("memory_forget",
                "删除一条记忆。用户要求“忘掉/不要记住……”，或记忆已过时且不再需要时调用；"
                        + "只能删除当前发言者自己的个人记忆，或（已认证管理员）本群共享记忆。"
                        + "先 memory_search 找到 id，删除后在回复里简短确认；不要删除别人的记忆。",
                schema, false);
    }

    @Override
    public boolean runsOnServerThread() {
        return false;
    }

    @Override
    public JsonObject invoke(JsonObject args, ToolContext context) {
        String id = GroupAtMessage.str(args, "id", "");
        boolean deleted = store.forget(context.request(), id);
        JsonObject data = new JsonObject();
        data.addProperty("id", id);
        data.addProperty("deleted", deleted);
        return data;
    }
}
