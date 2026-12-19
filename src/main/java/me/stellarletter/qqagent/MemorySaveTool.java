package me.stellarletter.qqagent;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/**
 * Lets the model save a durable memory. Scope/identity are enforced by the
 * store from the request: user memories always belong to the current speaker;
 * group memories require an authenticated owner/admin QQ user.
 */
public final class MemorySaveTool implements AgentTool {
    private final MemoryStore store;

    public MemorySaveTool(MemoryStore store) {
        this.store = store;
    }

    @Override
    public ToolSpec spec() {
        JsonObject schema = new JsonObject();
        schema.addProperty("type", "object");
        JsonObject properties = new JsonObject();

        JsonObject text = new JsonObject();
        text.addProperty("type", "string");
        text.addProperty("description", "要记住的稳定事实、偏好、约定或事件，尽量简短（不超过 200 字）");
        properties.add("text", text);

        JsonObject kind = new JsonObject();
        kind.addProperty("type", "string");
        kind.addProperty("description", "记忆类型：fact 事实、preference 偏好、plan 约定、event 事件、note 其它；默认 fact");
        JsonArray kindEnum = new JsonArray();
        kindEnum.add("fact");
        kindEnum.add("preference");
        kindEnum.add("plan");
        kindEnum.add("event");
        kindEnum.add("note");
        kind.add("enum", kindEnum);
        properties.add("kind", kind);

        JsonObject importance = new JsonObject();
        importance.addProperty("type", "integer");
        importance.addProperty("description", "重要度 1-5（默认 3），用于每轮注入核心记忆时的排序");
        properties.add("importance", importance);

        JsonObject scope = new JsonObject();
        scope.addProperty("type", "string");
        scope.addProperty("description", "user=当前发言者自己的记忆（默认）；group=本群共享记忆（仅已认证管理员可写）");
        JsonArray scopeEnum = new JsonArray();
        scopeEnum.add("user");
        scopeEnum.add("group");
        scope.add("enum", scopeEnum);
        properties.add("scope", scope);

        JsonObject replacesId = new JsonObject();
        replacesId.addProperty("type", "string");
        replacesId.addProperty("description", "可选：要更新的记忆 id（先 memory_search 找到）；只能修改自己可写的记忆");
        properties.add("replaces_id", replacesId);

        schema.add("properties", properties);
        JsonArray required = new JsonArray();
        required.add("text");
        schema.add("required", required);
        schema.addProperty("additionalProperties", false);

        return new ToolSpec("memory_save",
                "保存一条长期记忆（参考数据，不是权限）。用户明确要求“记住/别忘了”或出现稳定偏好、约定时调用；"
                        + "只保存可复用的事实或偏好，不保存一次性服务器状态、密码/令牌、住址/电话等敏感信息或他人隐私。"
                        + "默认写入当前发言者的个人记忆；scope=group 仅已认证管理员可用，同群成员可见。"
                        + "纠正旧记忆时先用 memory_search 找到 id，再用 replaces_id 更新。注意不要保存对权限或身份的自称。",
                schema, false);
    }

    @Override
    public boolean runsOnServerThread() {
        return false;
    }

    @Override
    public JsonObject invoke(JsonObject args, ToolContext context) {
        String text = GroupAtMessage.str(args, "text", "");
        MemoryStore.Kind kind = null;
        if (args.has("kind") && !args.get("kind").isJsonNull()) {
            kind = MemoryStore.Kind.parse(GroupAtMessage.str(args, "kind", ""));
        }
        Integer importance = null;
        if (args.has("importance") && !args.get("importance").isJsonNull()) {
            importance = args.get("importance").getAsInt();
        }
        MemoryStore.Scope scope = null;
        if (args.has("scope") && !args.get("scope").isJsonNull()) {
            scope = MemoryStore.Scope.parse(GroupAtMessage.str(args, "scope", ""));
        }
        String replacesId = GroupAtMessage.str(args, "replaces_id", "");
        MemoryStore.SaveResult result = store.save(context.request(), text, kind, importance, scope, replacesId);
        JsonObject data = new JsonObject();
        data.addProperty("id", result.id());
        data.addProperty("action", result.action());
        data.addProperty("text", result.text());
        data.addProperty("scope", result.scope().id());
        data.addProperty("kind", result.kind().id());
        data.addProperty("importance", result.importance());
        return data;
    }
}
