# 游戏内聊天接入（0.12.0）

MCAgent 除了 QQ 群消息外，也把 Minecraft 游戏内公共聊天作为消息来源。游戏内消息与 QQ 群消息共用同一套 Agent、工具、知识库、记忆与权限判定，但按来源隔离会话/记忆作用域，并把回复发回来源渠道。

> Fabric 版入口是 `ServerMessageEvents.CHAT_MESSAGE`（`ChatType.CHAT`）；Paper 插件版（0.15.0）入口是 `AsyncChatEvent`（读取 `originalMessage()`），指令通过 `plugin.yml` 注册，工具主线程调度改用 `GlobalRegionScheduler`。行为、线程与数据格式一致，平台层映射详见 [paper.md](paper.md)。

## 行为映射

| 游戏内输入 | 等同的 QQ 行为 | 处理 |
|---|---|---|
| `@机器人名 内容` | `GROUP_AT_MESSAGE_CREATE`（@ 机器人） | 去掉 `@名字` 后直接进入 Agent 一轮；最终回复广播到游戏内公共聊天 |
| 不含 @ 的聊天 | `GROUP_MESSAGE_CREATE`（群全量消息） | 写入游戏全量消息文件，由 LLM 判断是否点名/称呼机器人；命中后执行**主动激活轮次** |
| `@机器人名 /sudo 内容` | QQ 消息开头的 `/sudo` | 仅当发言玩家的游戏账号绑定的 QQ 身份在 `auth.json` 中为 `owner`/`admin` 时授权；否则直接拒绝 |
| `/sudo 内容`（游戏命令） | 同上（命令形式） | 仅真实游戏内玩家可用；同样校验绑定与认证角色；控制台/RCON/命令方块不可执行 |

- 机器人称呼统一使用顶层 `botNames`（默认 `["MCAgent"]`），同时用于 QQ 全量消息判断、游戏内 @ 识别和游戏全量消息判断。匹配 `@名字` 时忽略大小写、优先匹配较长的名字；`@MCAgent2` 这类后面紧跟 ASCII 字母/数字/下划线的文本不算匹配，`@小助手你好` 这类后面直接跟中文的写法算匹配。所有匹配到的 `@名字` 都会从消息内容中去掉。
- 游戏内非 @ 消息即使以 `/sudo` 开头也**不会**获得 sudo（与 QQ 全量消息触发的主动激活轮次一致：主动轮永不解析 `/sudo`）。
- 游戏内聊天只处理公共聊天（Fabric：`ChatType.CHAT`；Paper：普通玩家聊天触发的 `AsyncChatEvent`）。`/msg`、队伍消息、`/me` 等其他聊天类型以及所有 `/` 命令消息不会进入游戏聊天入口（`/sudo` 命令除外）。

## 配置

```json
{
  "botNames": ["MCAgent"],
  "gameChat": {
    "enabled": true
  },
  "groupMessages": {
    "maxMessages": 500,
    "activation": {
      "enabled": false,
      "batchSeconds": 10,
      "cooldownSeconds": 30,
      "botPerMinute": 30,
      "groupPerMinute": 20,
      "groupPerDay": 1000
    }
  }
}
```

- `botNames`：机器人称呼/别名清单（去空、去重，最多 10 个，每个最多 40 字符）。旧的 `groupMessages.activation.names` 已移除，请改用 `botNames`。
- `gameChat.enabled`：游戏内聊天接入总开关，默认 `true`。启用后：@ 轮次直接生效；非 @ 消息写入 `plugins/MCAgent/game-messages/` 并使用 `groupMessages.maxMessages` 作为保留条数。
- 游戏内非 @ 消息的 LLM 判断与 QQ 群全量消息共用 `groupMessages.activation` 的 `enabled`、`batchSeconds`、`cooldownSeconds` 与主动消息额度。要让游戏内非 @ 消息主动发言，需 `gameChat.enabled=true` 且 `groupMessages.activation.enabled=true`；不需要 QQ 群全量消息时可令 `groupMessages.enabled=false`。@ 直接轮不依赖 `activation.enabled`。
- 仍沿用现有 MCAgent 启动条件：需要 `enabled=true` 与可用的 QQ `appId`/`appSecret`（运行时才会创建游戏聊天服务）；QQ 网关未连上不影响游戏内轮次。

## /sudo 规则

- `/sudo` 的授权仍只看服务端状态，不信模型参数或聊天自称。游戏内判定链为：`玩家 UUID → plugins/MCAgent/bindings.json 的绑定 → (group_openid, member_openid) → plugins/MCAgent/auth.json 的角色`。只有绑定到的 QQ 身份为 `owner` 或 `admin` 才授予本轮 sudo；OP 本身不算授权，未绑定或绑定到未认证 QQ 身份的账号会被拒绝。
- 游戏账号需要先用现有 `/mcagent bind <回执号>` 流程绑定到已认证的 QQ 身份。同一次 `/sudo` 只授权本轮；下一条消息需要重新写 `/sudo`。
- `/sudo <内容>` 命令只注册给真实玩家（`PLAYER_ONLY`）；控制台、RCON、命令方块不可用。`@机器人名 /sudo <内容>` 的聊天写法也支持，因为开头的 `@名字` 让整条消息成为聊天消息而不是游戏命令。
- `@机器人名 /sudo ...` 对未绑定/未认证账号会被 AgentCore 在进入模型前拒绝，并把拒绝原因发到游戏聊天。`/sudo` 命令的拒绝只回给执行者本人。
- QQ 侧 `/sudo` 规则不变：需要 QQ 身份通过控制台 `/mcagent auth` 认证。

## 主动轮次与发送

- 游戏内非 @ 消息经 `MCAgent-GameMessages` 线程批量判断后，命中消息进入 `MCAgent-Worker` 的主动激活轮次（`AgentRequest.proactive=true`、`sudo=false`）。系统提示追加【游戏内聊天】与游戏版【主动激活】规则块。
- 主动轮次中只有模型调用 `send_game_message(text)` 才会真正广播到游戏内聊天；不调用则保持安静，最终文字不会发送。该工具只在游戏主动轮次可见/可用，QQ 主动轮次使用 `send_group_message`，两者互不可见。
- 非 @ 触发和主动发言沿用 `ProactiveMessageLimiter`：Bot 每分钟、按渠道的每分钟、每日额度都计入；游戏渠道在额度统计中使用独立分组 `mcagent:game-chat`，与 QQ 群分组分别计数。主动轮失败只记日志，不向游戏内发兜底消息。
- @ 直接轮和 `/sudo` 命令使用现有 `RateLimiter`（`agent.rateLimit` 配置），游戏渠道作为独立分组；通过后才投递到容量 32 的 `MCAgent-Worker`。频道限流丢弃记详细日志。

## 会话、记忆与工具

- 游戏会话使用伪群标识 `mcagent:game-chat`，成员标识为玩家 UUID；与 QQ 群会话/群共享记忆不混用。游戏内记忆和 QQ 记忆默认独立。
- 游戏轮次的身份备注写“当前发言者是游戏内玩家「名字」”，并说明其绑定 QQ 身份是否已认证、本轮 sudo 状态和可用的文件工具 scope；QQ 轮次保持原有备注。
- `request_qq_auth` 与 `request_qq_bind` 只在 QQ 群轮次可用；游戏内轮次不提供（避免用伪群 id 生成 QQ 回执）。
- 回复：@ 直接轮与失败兜底的最终文字广播到所有在线玩家，前缀为 `[<botNames 第一个名字>] `（默认 `[MCAgent] `），仍按 `llm.maxReplyCodePoints` 拆段、每轮最多 5 段；发送回到主线程（Fabric：`server.executeIfPossible(...)` + `broadcastSystemMessage`；Paper：`GlobalRegionScheduler` 上向在线玩家与控制台发送 Adventure Component）。游戏内回复不转发到 QQ 群，QQ 回复也不转发到游戏内。QQ 0.11.0 起回复使用 QQ Markdown；游戏内聊天不渲染 Markdown，追加的游戏规则要求模型在游戏轮次使用纯文本（不用 Markdown 标记、不用 `---` 分条），清洗和超长分段仍沿用同一套 `TextSanitizer`。

## 线程与数据

- `MCAgent-GameChat`：低优先级单线程，处理游戏内聊天入队、@ 识别、限流与直接轮投递；Fabric 的 `ServerMessageEvents.CHAT_MESSAGE` / Paper 的 `AsyncChatEvent` 回调只入队。
- `MCAgent-GameMessages`：游戏全量消息的落盘与 LLM 判断（独立于 QQ 的 `MCAgent-GroupMessages`）。
- `MCAgent-Worker`：Agent/LLM/工具执行；工具通过 `server.execute`（Fabric）或 `GlobalRegionScheduler.execute`（Paper）回到主线程。
- 游戏全量消息保存在 `plugins/MCAgent/game-messages/`（JSONL，格式与 `group-messages` 相同；伪群 id 含冒号，文件名用哈希）。文件含玩家名、UUID 与聊天内容，属于运行数据，不进 git、不公开分享。
- 旧配置里的 `groupMessages.activation.names` 不再读取；升级后如自定义过称呼，请把同样的内容写到顶层 `botNames`（未写时默认 `MCAgent`）。

## 限制

- 需要 Minecraft 服务端启用 MCAgent 运行时（现有 QQ credentials 也需存在）；停服/禁用 MCAgent 时游戏内聊天不会处理。
- 只有公共聊天；私聊、队伍聊天、命令消息（`/sudo` 命令除外）不处理。
- 游戏账号绑定按 UUID 保存；离线模式（测试服）使用按名字派生的离线 UUID，改名会导致 UUID 变化而失去绑定关系。正式服/正版 UUID 不受改名影响。
- 注册了根命令 `/sudo`：若其他模组也注册同名根命令，会产生命令冲突，需要调整或去掉该命令并仅使用 `@名字 /sudo ...` 写法。
- 已有部署的 `plugins/MCAgent/system-prompt.txt` 不会自动更新成渠道中性措辞；代码每轮仍会追加游戏内规则和身份备注，所以游戏内轮次能正常工作，但建议参考新版默认提示词手动调整。
