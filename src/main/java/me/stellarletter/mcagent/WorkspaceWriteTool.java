package me.stellarletter.mcagent;

import java.util.List;

import com.google.gson.JsonObject;

/** Creates or overwrites a UTF-8 text file. */
public final class WorkspaceWriteTool implements AgentTool {
    private final WorkspaceStore store;

    public WorkspaceWriteTool(WorkspaceStore store) {
        this.store = store;
    }

    @Override
    public ToolSpec spec() {
        JsonObject properties = new JsonObject();
        properties.add("path", WorkspaceToolSupport.pathProperty("文件路径（相对于所选 scope 的根）；父目录自动创建"));
        JsonObject content = new JsonObject();
        content.addProperty("type", "string");
        content.addProperty("description", "完整的 UTF-8 文本内容");
        properties.add("content", content);
        JsonObject overwrite = new JsonObject();
        overwrite.addProperty("type", "boolean");
        overwrite.addProperty("description", "目标已存在时必须设为 true 才会覆盖（默认 false）");
        properties.add("overwrite", overwrite);
        return WorkspaceToolSupport.spec("workspace_write",
                "创建或覆盖文本文件（UTF-8）。覆盖已有文件必须 overwrite=true；自动创建父目录；"
                        + "受单文件大小与工作区文件数/总大小限制。scope=shared 所有会话可读写；"
                        + "scope=safe 仅服务端认证的服主/管理员；scope=any 服务器目录内任意文件，仅本轮 sudo 授权时可用。"
                        + "已有文件请先用 workspace_read 读取。",
                properties, List.of("path", "content"), false);
    }

    @Override
    public boolean runsOnServerThread() {
        return false;
    }

    @Override
    public JsonObject invoke(JsonObject args, ToolContext context) {
        boolean overwrite = args.has("overwrite") && !args.get("overwrite").isJsonNull()
                && args.get("overwrite").getAsBoolean();
        return store.write(context.request(), GroupAtMessage.str(args, "scope", ""),
                GroupAtMessage.str(args, "path", ""), GroupAtMessage.str(args, "content", ""), overwrite);
    }
}
