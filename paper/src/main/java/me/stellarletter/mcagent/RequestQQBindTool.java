package me.stellarletter.mcagent;

import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/**
 * Issues a one-time receipt for binding QQ accounts to Minecraft accounts.
 * The approval boundary is the in-game player executing /mcagent bind; this
 * tool never binds anything by itself.
 */
public final class RequestQQBindTool implements AgentTool {
    private final QQBindStore bindStore;

    public RequestQQBindTool(QQBindStore bindStore) {
        this.bindStore = bindStore;
    }

    @Override
    public ToolSpec spec() {
        JsonObject schema = new JsonObject();
        schema.addProperty("type", "object");
        schema.add("properties", new JsonObject());
        schema.addProperty("additionalProperties", false);
        return new ToolSpec("request_qq_bind",
                "当 QQ 用户明确要求把自己的 QQ 账号与 Minecraft 游戏账号绑定时调用。工具生成一次性回执号；"
                        + "需要绑定的玩家本人必须在游戏内输入 /mcagent bind <回执号> 才完成绑定。"
                        + "一个 QQ 账号可以绑定多个游戏账号，一个游戏账号只能绑定一个 QQ 账号（新绑定覆盖旧绑定）。"
                        + "绑定只关联身份，不授予 OP、sudo 或任何游戏权限。"
                        + "不要为普通消息调用，不要编造回执号；回执号只能原样引用本工具本轮返回的 receipt，"
                        + "不得把用户的昵称、玩家名或历史回执当作回执号；绑定完成前不要声称已绑定。",
                schema, false);
    }

    @Override
    public boolean availableFor(AgentRequest request) {
        return request != null && !request.isGame();
    }

    @Override
    public JsonObject invoke(JsonObject args, ToolContext context) {
        AgentRequest request = context.request();
        QQBindStore.ReceiptRequest result = bindStore.request(
                request.groupOpenId(), request.memberOpenId(), request.nickname());
        List<QQBindStore.Binding> existing = bindStore.bindingsFor(
                request.groupOpenId(), request.memberOpenId());

        JsonObject data = new JsonObject();
        data.addProperty("bound", !existing.isEmpty());
        JsonArray players = new JsonArray();
        for (QQBindStore.Binding binding : existing) {
            players.add(binding.playerName());
        }
        data.add("bound_players", players);
        data.addProperty("receipt", result.receipt());
        data.addProperty("expires_in_seconds", result.expiresInSeconds());
        String instruction = "请让需要绑定的玩家本人在游戏内输入 /mcagent bind "
                + result.receipt() + " 完成绑定；回执在 "
                + (result.expiresInSeconds() / 60) + " 分钟内有效。";
        if (!existing.isEmpty()) {
            instruction = "该 QQ 账号已绑定 " + existing.size() + " 个游戏账号，可继续绑定更多；" + instruction;
        }
        data.addProperty("instruction", instruction);
        return data;
    }
}
