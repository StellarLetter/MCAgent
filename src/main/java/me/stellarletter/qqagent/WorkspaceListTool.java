package me.stellarletter.qqagent;

import java.util.List;

import com.google.gson.JsonObject;

/** Lists a directory inside a workspace or (with sudo) the server directory. */
public final class WorkspaceListTool implements AgentTool {
    private final WorkspaceStore store;

    public WorkspaceListTool(WorkspaceStore store) {
        this.store = store;
    }

    @Override
    public ToolSpec spec() {
        JsonObject properties = new JsonObject();
        properties.add("path", WorkspaceToolSupport.pathProperty("目录路径；省略或留空表示根目录"));
        return WorkspaceToolSupport.spec("workspace_list",
                "列出工作区目录（名称、类型、大小，最多 200 项）。scope=shared 所有会话可读写；"
                        + "scope=safe 仅服务端认证的服主/管理员；scope=any 服务器目录内任意目录，仅本轮 sudo 授权时可用。",
                properties, List.of(), true);
    }

    @Override
    public boolean runsOnServerThread() {
        return false;
    }

    @Override
    public JsonObject invoke(JsonObject args, ToolContext context) {
        return store.list(context.request(), GroupAtMessage.str(args, "scope", ""),
                GroupAtMessage.str(args, "path", ""));
    }
}
