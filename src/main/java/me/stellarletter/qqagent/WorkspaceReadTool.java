package me.stellarletter.qqagent;

import java.util.List;

import com.google.gson.JsonObject;

/** Reads a UTF-8 text file. */
public final class WorkspaceReadTool implements AgentTool {
    private final WorkspaceStore store;

    public WorkspaceReadTool(WorkspaceStore store) {
        this.store = store;
    }

    @Override
    public ToolSpec spec() {
        JsonObject properties = new JsonObject();
        properties.add("path", WorkspaceToolSupport.pathProperty("文件路径（相对于所选 scope 的根）"));
        return WorkspaceToolSupport.spec("workspace_read",
                "读取文本文件（UTF-8，大小上限由配置决定，默认 16 KiB）。不能读取二进制或非普通文件。"
                        + "scope=shared 所有会话可读写；scope=safe 仅服务端认证的服主/管理员；"
                        + "scope=any 服务器目录内任意文件，仅本轮 sudo 授权时可用。",
                properties, List.of("path"), true);
    }

    @Override
    public boolean runsOnServerThread() {
        return false;
    }

    @Override
    public JsonObject invoke(JsonObject args, ToolContext context) {
        return store.read(context.request(), GroupAtMessage.str(args, "scope", ""),
                GroupAtMessage.str(args, "path", ""));
    }
}
