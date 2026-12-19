package me.stellarletter.qqagent;

import java.util.List;

import com.google.gson.JsonObject;

/** Deletes a file or directory; only available in a sudo-authorized turn. */
public final class WorkspaceDeleteTool implements AgentTool {
    private final WorkspaceStore store;

    public WorkspaceDeleteTool(WorkspaceStore store) {
        this.store = store;
    }

    @Override
    public ToolSpec spec() {
        JsonObject properties = new JsonObject();
        properties.add("path", WorkspaceToolSupport.pathProperty("要删除的文件或目录路径（相对于所选 scope 的根）"));
        JsonObject recursive = new JsonObject();
        recursive.addProperty("type", "boolean");
        recursive.addProperty("description", "目录非空时必须为 true 才会递归删除（默认 false）");
        properties.add("recursive", recursive);
        return WorkspaceToolSupport.spec("workspace_delete",
                "删除文件或目录。仅在本轮系统身份备注写明 sudo 授权=已使用时可用（服务端强制，"
                        + "无论 scope 是 shared、safe 还是 any）；scope=any 限服务器目录内；"
                        + "非空目录需 recursive=true；不能删除工作区根目录或服务器根目录。",
                properties, List.of("path"), false);
    }

    @Override
    public boolean runsOnServerThread() {
        return false;
    }

    @Override
    public JsonObject invoke(JsonObject args, ToolContext context) {
        boolean recursive = args.has("recursive") && !args.get("recursive").isJsonNull()
                && args.get("recursive").getAsBoolean();
        return store.delete(context.request(), GroupAtMessage.str(args, "scope", ""),
                GroupAtMessage.str(args, "path", ""), recursive);
    }
}
