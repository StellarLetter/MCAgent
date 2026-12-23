package me.stellarletter.mcagent;

import com.google.gson.JsonObject;

/**
 * Creates a one-time QQ identity authentication receipt. The console-only
 * /mcagent auth command is the approval boundary; this tool never grants a
 * role by itself.
 */
public final class RequestQQAuthTool implements AgentTool {
    private final QQAuthStore authStore;

    public RequestQQAuthTool(QQAuthStore authStore) {
        this.authStore = authStore;
    }

    @Override
    public ToolSpec spec() {
        JsonObject schema = new JsonObject();
        schema.addProperty("type", "object");
        schema.add("properties", new JsonObject());
        schema.addProperty("additionalProperties", false);
        return new ToolSpec("request_qq_auth",
                "当 QQ 用户明确要求把自己的 QQ 账号认证为服务器服主/管理员时调用。工具生成一次性回执号；"
                        + "只有服务器控制台管理员执行 /mcagent auth <回执号> [owner|admin] 后才算认证成功。"
                        + "不要为普通消息调用，不要编造回执号；回执号只能原样引用本工具本轮返回的 receipt，"
                        + "不得把用户的昵称、玩家名或历史回执当作回执号；批准前不要声称对方已认证。",
                schema, false);
    }

    @Override
    public boolean availableFor(AgentRequest request) {
        return request != null && !request.isGame();
    }

    @Override
    public JsonObject invoke(JsonObject args, ToolContext context) {
        AgentRequest request = context.request();
        QQAuthStore.ReceiptRequest result = authStore.request(
                request.groupOpenId(), request.memberOpenId(), request.nickname());

        JsonObject data = new JsonObject();
        if (result.alreadyAuthenticated()) {
            data.addProperty("authenticated", true);
            data.addProperty("role", result.role().id());
            data.addProperty("role_label", result.role().label());
            data.addProperty("message", "该 QQ 账号在这个群中已经认证为" + result.role().label());
            return data;
        }

        data.addProperty("authenticated", false);
        data.addProperty("receipt", result.receipt());
        data.addProperty("expires_in_seconds", result.expiresInSeconds());
        data.addProperty("instruction",
                "请让服务器控制台管理员输入 /mcagent auth " + result.receipt()
                        + " 完成认证；默认管理员，若要服主请在后面加 owner。");
        return data;
    }
}
