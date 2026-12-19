package me.stellarletter.mcagent;

import java.util.List;

import com.google.gson.JsonObject;

/** Replaces exact text inside a UTF-8 file. */
public final class WorkspaceEditTool implements AgentTool {
    private final WorkspaceStore store;

    public WorkspaceEditTool(WorkspaceStore store) {
        this.store = store;
    }

    @Override
    public ToolSpec spec() {
        JsonObject properties = new JsonObject();
        properties.add("path", WorkspaceToolSupport.pathProperty("文件路径（相对于所选 scope 的根）"));
        JsonObject oldText = new JsonObject();
        oldText.addProperty("type", "string");
        oldText.addProperty("description", "要替换的原文，必须与文件内容精确匹配");
        properties.add("old_text", oldText);
        JsonObject newText = new JsonObject();
        newText.addProperty("type", "string");
        newText.addProperty("description", "替换后的文本；可以为空字符串");
        properties.add("new_text", newText);
        JsonObject replaceAll = new JsonObject();
        replaceAll.addProperty("type", "boolean");
        replaceAll.addProperty("description", "old_text 出现多次时是否全部替换（默认 false；false 时遇到多处匹配会报错）");
        properties.add("replace_all", replaceAll);
        return WorkspaceToolSupport.spec("workspace_edit",
                "用 old_text 精确替换文本文件中的内容为 new_text。old_text 出现多次时需 replace_all=true，"
                        + "否则报错；UTF-8 文本，大小限制同写入。scope 含义同 workspace_list；"
                        + "scope=any 仅本轮 sudo 授权时可用。建议先 workspace_read 确认原文。",
                properties, List.of("path", "old_text", "new_text"), false);
    }

    @Override
    public boolean runsOnServerThread() {
        return false;
    }

    @Override
    public JsonObject invoke(JsonObject args, ToolContext context) {
        boolean replaceAll = args.has("replace_all") && !args.get("replace_all").isJsonNull()
                && args.get("replace_all").getAsBoolean();
        return store.edit(context.request(), GroupAtMessage.str(args, "scope", ""),
                GroupAtMessage.str(args, "path", ""), GroupAtMessage.str(args, "old_text", ""),
                GroupAtMessage.str(args, "new_text", ""), replaceAll);
    }
}
