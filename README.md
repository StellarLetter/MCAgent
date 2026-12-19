# QQAgent

Minecraft **26.4 / Fabric 服务端**上的轻量 QQ 群 @ 助手：

> Agent 框架方案与取舍：[docs/agent-framework.md](docs/agent-framework.md)
> 记忆功能方案（草案，未实现）：[docs/memory.md](docs/memory.md)

## 当前版本（0.6.2）

- 独立 QQ 官方机器人，WebSocket 接收 `GROUP_AT_MESSAGE_CREATE`；
- 一次 QQ 消息进入 **单 worker 线程** 的 AgentLoop，模型通过 **原生 OpenAI tool calling** 调用服务器工具；
- 只读工具：
  - `get_server_status`：在线人数、最大人数、TPS、MSPT、运行时长；
  - `list_players`：在线玩家名（不返回 UUID、IP、坐标、背包）；
- **`execute_game_command`**：执行 `config/qqagent.json` 中 `agent.gameCommands.commands` 白名单里的 Minecraft 指令；工具默认不启用，且不能执行白名单外的命令；
- **QQ 自助认证**：用户 @ 机器人明确请求认证时，`request_qq_auth` 生成回执号；只有服务端控制台/RCON 执行 `/qqagent auth <回执号> [owner|admin]` 才生效，与游戏内玩家/OP 身份独立；
- **QQ 绑定游戏账号**：用户 @ 机器人明确请求绑定时，`request_qq_bind` 生成回执号；由需要绑定的玩家**本人在游戏内**执行 `/qqagent bind <回执号>`（普通玩家即可，无需 OP）完成绑定，每个 QQ 可绑多个游戏账号、每个游戏账号只能绑一个 QQ；绑定只关联身份，不授予 OP/sudo 或任何游戏权限；
- **`/sudo`**：已认证的 QQ 用户可在某条消息开头加 `/sudo`，仅允许**本轮**使用 `execute_game_command` 的 `command` 字段执行白名单外命令；未认证用户会被直接拒绝；
- **渐进式披露知识库**：`config/qqagent/kb/<知识库 id>/` 下的 `base.json` + Markdown 条目；系统提示只注入知识库目录（名称/简介/条目数），模型用 `knowledge_list`（列目录/搜索）和 `knowledge_read`（读全文）按需加载；`execute_game_command` 执行任何指令前必须在**本轮**先 `knowledge_read` 读 `mc-commands` 中对应指令条目，服务端强制校验，未读或缺少条目会被拒绝。默认附带的三个知识库：`mc-common`（游戏常识，来源 Minecraft Wiki）、`mc-commands`（原版 + mod + 自研 mod 指令，每个指令根一条）、`server`（本服务器必要知识，逐条经服主审批）。支持自动/命令热重载、`/qqagent kb create` 新建知识库；详见 [docs/knowledge-base.md](docs/knowledge-base.md)。
- 系统提示词和用户消息模板独立为 `config/qqagent/system-prompt.txt`、`config/qqagent/user-message.txt`；修改后 `/qqagent reload` 生效；
- 认证记录持久化在 `config/qqagent/auth.json`，绑定记录持久化在 `config/qqagent/bindings.json`；待处理回执只在内存、10 分钟过期；
- 模型最终回复以 `msg_id` 被动回复；超过 `llm.maxReplyCodePoints`（每条上限）时按句末/逗号/空格边界拆成多条（同一条用户消息最多 5 条被动回复，`msg_seq` 递增），仍然超出时最后一条以 `…（后续内容过长，已省略）` 标出，不再无声截断；
- 按 `(group_openid, member_openid)` 保留最近 8 条消息（4 轮）的短期上下文，TTL 10 分钟、最多 256 个 session；只在内存，不持久化、不混用户；
- 限流：3 秒冷却、6 次/分/用户、12 次/分/群；worker 队列 32；
- `/qqagent reload`：异步重新读取配置与提示词、重建模型/工具/会话并重连 QQ 网关，不阻塞服务器主线程；
- 工具执行一律通过 `server.execute(...)` 回到 Minecraft 主线程；模型/QQ 网络不占主线程。

## 非目标

没有实现：C2C 私聊、群全量消息、主动消息/游戏事件播报、游戏聊天桥接、媒体收发、未认证用户的任意 console 命令/Shell、跨重启 QQ 对话记忆、多 agent、DSH/外部 Agent 依赖。普通请求只能执行配置中列出的命令模板；白名单外命令必须由已认证用户显式使用 `/sudo` 且经服务端记录为本轮授权。

## 前置条件

- Minecraft 26.4、Fabric Loader 0.20.1+、Fabric API 0.169.4+26.4、Java 25；
- 一个**独立的 QQ 官方机器人**（不要与 DSH 当前使用的 COSMOS 共用，同一个 bot 不要同时开两个网关连接）；
- 机器人需要能加入目标 QQ 群。个人主体机器人不能公开添加，创建者必须自己可操作群（你是群主/管理员）；
- 机器人需要具备群聊事件/群消息权限；
- 一个支持原生 `tool_calls` 的 OpenAI 兼容模型接口（当前 `deepseek-flash` 已实测支持）；该接口还必须能从 Minecraft 服务端网络访问；
- 可通过 @ 消息和被动回复完成本次范围，**不需要群主开启“主动消息”或“全量消息”**。本模组不主动向 QQ 发 MC 聊天。

如果机器人管理端启用了 IP 白名单，要把 Minecraft 正式服的出口 IPv4 加进去。

## 配置

配置文件为 `config/qqagent.json`。首次启动（或缺失时）会生成默认配置，安全默认 `enabled=false`。配置字段：

```json
{
  "enabled": true,
  "appId": "<APPID>",
  "appSecret": "<APPSECRET>",
  "tokenBase": "https://bots.qq.com",
  "apiBase": "https://api.sgroup.qq.com",
  "allowedGroupOpenIds": [],
  "llm": {
    "baseUrl": "https://api.deepseek.com",
    "apiKey": "<MODEL_API_KEY>",
    "model": "deepseek-flash",
    "timeoutSeconds": 20,
    "maxOutputTokens": 2048,
    "disableThinking": true,
    "reasoningEffort": "",
    "maxReplyCodePoints": 160,
    "maxInputCodePoints": 1200
  },
  "agent": {
    "maxSteps": 4,
    "maxToolCalls": 4,
    "requestTimeoutSeconds": 30,
    "toolTimeoutSeconds": 2,
    "detailedLog": true,
    "detailedLogFile": "logs/qqagent-detailed.log",
    "history": {
      "enabled": true,
      "maxMessages": 8,
      "ttlSeconds": 600,
      "maxSessions": 256
    },
    "rateLimit": {
      "cooldownSeconds": 3,
      "perUserPerMinute": 6,
      "perGroupPerMinute": 12
    },
    "tools": {
      "get_server_status": true,
      "list_players": true,
      "execute_game_command": false,
      "request_qq_auth": true,
      "request_qq_bind": true
    },
    "gameCommands": {
      "commands": [
        {
          "id": "list",
          "description": "列出当前在线玩家",
          "command": "list"
        },
        {
          "id": "say",
          "description": "向全服广播一条消息",
          "command": "say {message}",
          "arguments": {
            "message": {
              "description": "广播内容",
              "type": "string",
              "minLength": 1,
              "maxLength": 100
            }
          }
        }
      ]
    },
    "knowledge": {
      "enabled": true,
      "requireReadBeforeCommand": true,
      "autoReload": true,
      "maxEntryChars": 6000
    }
  }
}
```

说明：

- `allowedGroupOpenIds`：目标 QQ 群的 **group_openid**（不是 QQ 群号，不同 bot 的 openid 不同）。留空表示发现模式：接受所有群，并在日志里打印 `group_openid=...`；验证后建议填进列表。
- `appId/appSecret`、`llm.apiKey` 可分别用环境变量 `QQAGENT_APP_ID`、`QQAGENT_APP_SECRET`、`QQAGENT_LLM_API_KEY`（或 `DEEPSEEK_API_KEY`）提供；环境变量只在对应字段为空时生效。
- `tokenBase`：DSH 内置 SDK 和本机实测使用 `https://bots.qq.com`；官方文档当前示例写 `https://api.bot.qq.com`，保留可配置。
- `apiBase`：生产环境默认 `https://api.sgroup.qq.com`；网关 URL 从 `/gateway` 返回值读取，不写死。
- `llm.baseUrl`：OpenAI 兼容 API 的 base（例如 `https://api.deepseek.com`、`http://127.0.0.1:11434/v1`）；自动追加以 `/chat/completions` 结尾的 endpoint，也接受完整 endpoint。
- `llm.maxOutputTokens`：请求里的 `max_tokens`，默认 2048（范围 64–8192）。注意推理 token（DeepSeek 推理模型的 `reasoning_content`）也计入这个预算：预算太小会在写出正文前被耗尽，表现为回答被截断、`finish_reason=length` 且正文为空，最终回复变成“助手暂时不可用”。0.6.1 起遇到 `finish_reason=length` 会记警告；若正文非空会给末尾补 `…`，正文为空则报错并在日志里提示提高上限或关闭思考。
- `llm.disableThinking`：为 `true` 时请求体附加 `"thinking": {"type": "disabled"}`（DeepSeek 推理模型可用；2026-12-18 实测 `deepseek-flash` 有效，响应里不再有 `reasoning_content`）。默认 `false`，避免其他 OpenAI 兼容服务因未知字段报错；使用 `deepseek-flash` 时建议开启。开启时不会再发送 `reasoning_effort`（以关闭思考为准）。
- `llm.reasoningEffort`：思考强度/推理强度，空字符串（默认）表示不发送该字段、由服务商决定（DeepSeek `deepseek-flash` 默认开启思考且 effort=high）。可选值（大小写不敏感，去掉首尾空白后）：`none`、`minimal`、`low`、`medium`、`high`、`xhigh`、`ultra`、`max`；其他值按未设置处理（空字符串，不发送该字段）。`disableThinking=true` 时不发送该字段。DeepSeek 官方映射：`minimal`→low，`medium`/`xhigh`→high，`ultra`→max；`none` 表示关闭思考。API 字段为 OpenAI 兼容的 `reasoning_effort`。
- `llm.maxReplyCodePoints`：单条 QQ 回复的最大码点数（默认 160，范围 40–1000）。超长回复会按句末（。！？；…等）→ 逗号/顿号/空格 → 硬切的优先级拆成多条被动回复，`msg_seq` 依次为 1..5；超过 5 条的部分省略，最后一条以 `…（后续内容过长，已省略）` 结尾。
- `agent.detailedLog` / `agent.detailedLogFile`：详细日志开关（默认 true）与文件路径（默认 `logs/qqagent-detailed.log`，相对服务端目录；绝对路径也接受）。详细日志每行一条事件，带时间、线程和类别（`receive`/`request`/`prompt`/`model-request`/`llm-request`/`llm-response`/`tool-result`/`reply`/`reply-sent`/`drop`/`error` 等），记录 QQ 消息文本、系统提示词、模型请求摘要与原始回复（含 reasoning 与 usage）、工具参数/结果、回复分段与发送结果；多行内容以 `\n` 转义在同一行。文件超过 8 MB 时下次打开会滚动为 `<文件名>.1`。开启后 `reload` 立即切换（config 重新读取后调用），关闭后不再写入。**注意：该文件含 QQ 消息与模型文本，属于调试数据，不要公开分享；appSecret、API key、access token 不会写入。**
- 旧的 v0.1 配置缺少 `agent` 段时会自动使用默认值；`agent.maxSteps` 等会被限制在安全范围内。
- `agent.tools.request_qq_auth` 默认 `true`，用于生成认证回执；即使关闭，已保存的认证角色仍可用于 `/sudo`。批准认证只能走仅控制台的 `/qqagent auth`。
- `agent.tools.request_qq_bind` 默认 `true`，用于生成 QQ 绑定回执；即使关闭，已保存的绑定仍会生效并注入每轮身份备注。批准绑定只能由游戏内玩家本人执行 `/qqagent bind`。
- 配置文件含密钥，**不要提交到 git**；`config/qqagent/auth.json` 包含 QQ openid/角色，`config/qqagent/bindings.json` 包含 QQ openid 与游戏账号 UUID/名字，都不要提交。

### 提示词文件

提示词不写死在代码里，位于：

- `config/qqagent/system-prompt.txt`：系统提示词；
- `config/qqagent/user-message.txt`：用户消息模板，必须包含 `{message}`，可使用 `{nickname}`。

文件不存在时自动生成默认内容；修改后执行 `/qqagent reload`（或重启）生效。用户消息模板采用一次替换，不会递归展开用户输入里的占位符。系统提示词为空、用户模板缺少 `{message}` 时，reload 会保留旧 runtime 并在日志中报错。

### 知识库（渐进式披露）

知识库位于 `config/qqagent/kb/`，每个子目录是一个知识库（`<base-id>/base.json` + 每个条目一个 `.md` 文件）。`base.json` 的 `role` 为 `general` 或 `commands`；指令库（`commands`）中每个条目的 frontmatter 用 `command`（必需）和 `aliases` 声明对应的指令根，例如 `command: give` 或 `command: //set`。条目格式与示例见 [docs/knowledge-base.md](docs/knowledge-base.md)。

- 默认附带三个知识库（资源打包在 jar 的 `qqagent/kb-defaults/`）：`mc-common`（我的世界游戏知识常识，来源 Minecraft Wiki）、`mc-commands`（游戏指令：原版指令来自 Minecraft Wiki，第三方 mod 指令来自 README/Modrinth/官方文档，自研 mod 指令由本 mod 仓库文档整理）、`server`（本服务器必要知识，11 条已逐条经服主审批）。首次启动且 `config/qqagent/kb` 不存在时会自动释放默认内容；已存在的目录不会被覆盖，方便直接编辑。
- **渐进式披露**：系统提示只注入知识库目录（名称、简介、条目数和指令前必读规则），条目正文不进入提示。模型角度先用 `knowledge_list` 列出知识库/条目或按关键词搜索，再用 `knowledge_read(kb, id)` 读取全文。
- **执行指令前必读（服务端强制）**：`execute_game_command`（白名单 `id` 或 sudo `command`）在执行前会检查本轮请求内是否 `knowledge_read` 过对应指令条目；`execute ... run ...` / `return run ...` 还必须读内层指令条目。指令根按聊天输入形式匹配（`give`、`//set`、`qqagent` 等），大小写/命名空间按 `CommandRoots` 归一化。未读或 `mc-commands` 缺少该指令条目时会拒绝执行；新增指令白名单/新 mod 指令时要同时补 `.md` 条目。
- **热重载**：
  - `/qqagent kb reload`：只重读知识库并原子换快照，不重连 QQ 网关、不清会话；
  - `/qqagent reload`：全量重载（配置/提示词/认证/知识库）并重连网关；
  - `agent.knowledge.autoReload=true`（默认）：每条 QQ 消息前做一次廉价的文件指纹检查（1 秒节流），改了 `kb/` 下的文件后下一条消息自动生效。
- **新建知识库**：`/qqagent kb create <id> <名称>` 创建空骨架并提交重载（id 为小写字母/数字/下划线/连字符，1–32 位）；也可以手动建目录写 `base.json`，再放 `.md` 条目。`/qqagent kb`、`/qqagent kb list` 查看摘要/详细列表。
- 配置：`agent.knowledge.enabled`（默认 true，false 时不注册知识工具、不注入目录、也不做指令前必读校验）、`requireReadBeforeCommand`（默认 true）、`autoReload`（默认 true）、`maxEntryChars`（读取时单条正文上限，默认 6000，范围 500–20000）。单条正文超出时截断并标记 `truncated`。
- 默认指令条目共 256 条（103 个原版根 + 130 个 WorldEdit 指令组 + 23 个 mod/自研指令；另有 `base.json`）；若指令库缺失或被删，受 `requireReadBeforeCommand` 保护的指令会被拒绝，请恢复条目或补充后再执行。

### execute_game_command 白名单

`agent.tools.execute_game_command` 默认 `false`。开启前请先配置 `agent.gameCommands.commands`；白名单为空时不会注册工具。**注意：工具注册要求 `agent.tools.execute_game_command=true` 且 `gameCommands.commands` 非空，两个条件缺一不可；只写 whitelist 而保留开关为 false，模型看不到 `execute_game_command`（只会看到 status/list/request_qq_auth/request_qq_bind）。改完配置要 `/qqagent reload` 或重启。** 每条命令包含：

- `id`：模型在工具参数中使用的命令 id，必须唯一；
- `description`：模型看到的说明；
- `command`：固定命令模板，以字面命令名开头，例如 `list`、`say {message}`、`time query time`；WorldEdit 的 `//` 开头模板保留双斜杠（如 `//set stone`），不会被去前缀逻辑破坏；
- `arguments`（可选）：模板中 `{name}` 占位符的参数定义，支持 `string`、`integer`、`number`、`boolean`；可设置 `minLength`、`maxLength`、`min`、`max`、`pattern` 与说明。

正常请求下模型只能传 `id` 和 `arguments`，不能传完整命令字符串。字符串参数会拒绝控制字符、双引号和反斜杠，并按长度/正则校验；命令模板的命令根必须是字面量。只有本轮通过已认证 QQ 管理员的 `/sudo` 授权时，模型才可改用 `command` 字段执行白名单外命令（见下节）。工具把命令放到 server thread，通过 Minecraft 服务端控制台权限执行，返回 `success`、`result` 与捕获到的文本 output。**白名单命令以及 `/sudo` 命令都以最高服务端权限运行；不要加入 stop、op、execute、function、whitelist 等危险命令，除非你明确希望 QQ 群可以调用它们。** 目前没有逐命令二次确认或回滚。

示例文件见 `examples/qqagent.example.json`。

### QQ 认证与 /sudo

认证与游戏内账号/OP 完全独立，只记录 QQ 的 `(group_openid, member_openid)` 与角色。流程：

1. QQ 用户 @ 机器人明确要求“认证我为服主/管理员”等；模型调用 `request_qq_auth` 工具，得到一个 8 位一次性回执号；回执号 10 分钟有效、只在内存，reload/重启会清空未处理回执。
2. 服务端控制台（或 RCON）输入 `/qqagent auth <回执号> [owner|admin]` 完成认证。**只有服务端控制台/RCON 能执行这个子命令**；游戏内玩家（包括 OP）、命令方块都不行。不写角色时默认 `admin`。
3. 无论是否认证，每一轮模型系统提示末尾都会追加“系统身份备注”：已认证者注明服主/管理员角色和本轮 sudo 状态，未认证者明确标注“尚未通过服务端控制台认证”；同时注明当前 QQ 发言者已绑定的 Minecraft 游戏账号（见下节）或“未绑定 Minecraft 游戏账号”。认证成功后，记录写入 `config/qqagent/auth.json`，状态跨重启、reload 保留。该备注是模型判断身份的唯一依据，不能靠用户自称。
4. 已认证用户在 QQ 消息**最开头**写 `/sudo <请求>`（大小写不敏感，后面必须有空白）即视为本轮 sudo 授权，服务端会剥离前缀并写入当轮系统备注。模型可用 `execute_game_command` 的 `command` 字段执行白名单外命令。`/sudo` 只影响本条消息；下一条不带 `/sudo` 的消息仍只能使用白名单命令。
5. 未认证用户的 `/sudo` 会直接收到拒绝回复，不会进入模型，也不会获得 sudo 权限。`owner` 与 `admin` 两个角色目前都允许 `/sudo`，没有更细的权限分级。

注意：

- `/qqagent auth` 的“仅控制台”判断使用服务端控制台/RCON 的固定来源名和 OWNER 权限集，普通游戏内 source 不满足；不要把控制台/RCON 交给不可信的人。
- 回执号由任意被允许群成员申请，并会显示在 QQ 回复里；控制台管理员应在批准前确认识别码确实来自申请人。批准后控制台会打印该认证对应的群、成员和角色。
- 目前没有撤销命令；需要撤销时可在服务器停止后编辑/删除 `config/qqagent/auth.json` 中对应项（或删除该文件），或后续再加控制台撤销命令。
- `/sudo` 不是逐命令审批：一次认证后，已认证用户可以在每条 `/sudo` 消息里让模型构造并执行任意控制台命令。请只把 `owner`/`admin` 授予可信 QQ 账号。

### QQ 绑定游戏账号

绑定与管理员/服主认证使用同一套一次性回执机制，但批准命令由**需要绑定的玩家本人在游戏内执行**，并且不涉及任何权限授予。流程：

1. QQ 用户 @ 机器人明确要求绑定自己的 Minecraft 账号；模型调用 `request_qq_bind` 生成 8 位一次性回执号（10 分钟有效、只在内存，reload/重启清空未处理回执）。QQ 已绑定过其他游戏账号不影响再次申请。
2. 需要绑定的玩家**本人**在游戏内输入 `/qqagent bind <回执号>`（任意普通玩家可用，不需要 OP；服务端控制台/RCON、命令方块不能执行）。执行者的 UUID 与玩家名就是被绑定的游戏账号。
3. 记录写入 `config/qqagent/bindings.json` 并跨重启、reload 保留；每轮模型系统提示末尾的“系统身份备注”会追加当前 QQ 发言者已绑定的游戏账号名，或标注“未绑定 Minecraft 游戏账号”。

规则与注意：

- 一个 QQ 账号（按 `group_openid` + `member_openid` 区分）可绑定多个游戏账号；一个游戏账号（UUID）只能绑定一个 QQ 账号。玩家以自己的账号执行绑定回执时，会覆盖该游戏账号原有的 QQ 绑定（命令回复会提示“覆盖了该游戏账号原有的 QQ 绑定”）；同一 QQ 重复绑定同一账号只更新玩家名/时间。
- 绑定只表示 QQ 与游戏账号由同一人使用，**不授予 OP、`/sudo`、LuckPerms/WorldEdit 权限或 SMPAuth 邀请额度**，也与管理员/服主认证相互独立（认证仍只能走控制台 `/qqagent auth`）。
- 回执号会出现在群里的机器人回复中，群里任何能执行游戏内命令的人都可能抢先用它绑定；绑定不授予任何权限，但如需清理，停服后编辑/删除 `config/qqagent/bindings.json` 中对应项即可（目前没有解绑/撤销命令）。
- 和认证回执一样，为同一 QQ 身份重新申请回执会使旧回执失效。
- 已存在的 `config/qqagent/system-prompt.txt` 不会随版本自动更新；要让模型稳定地主动调用 `request_qq_bind`，请参考新版默认提示词，把 `request_qq_bind` 的说明行（以及 `/qqagent bind` 例外）手动加入该文件并 `/qqagent reload`。即使未改，工具说明本身也会告诉模型何时使用该工具。

## 管理命令（需要 OP / GAMEMASTERS）

```
/qqagent status
/qqagent reload
/qqagent kb | kb list | kb reload | kb create <id> <名称>
/qqagent auth <回执号> [owner|admin]   （仅服务端控制台/RCON）
/qqagent bind <回执号>                （仅游戏内玩家本人，无需 OP）
```

- `status`：显示 enabled、运行状态、网关是否 READY、队列、已发现/允许的群、模型、工具列表、知识库摘要（bases/entries/warnings）、session 数量、认证管理员/待处理认证回执数量、绑定游戏账号数/待处理绑定回执数量、限流/丢弃计数、重载次数、最近网关错误。不会显示 token/secret/appSecret。
- `reload`：提交一个后台重载任务，立即返回，不阻塞主线程。它会重新读取 `config/qqagent.json`、两个提示词文件、`config/qqagent/auth.json`、`config/qqagent/bindings.json` 和知识库，必要时停掉旧网关、创建新 runtime 并重连。
  - 配置文件/提示词/认证文件解析失败时**保留旧 runtime**，不会让 bot 因一次保存错误直接离线；
  - 新配置 `enabled=false` 或凭据为空时会停掉旧 runtime；
  - 重载会清空短期会话、待处理认证/绑定回执和限流状态（已认证记录与绑定记录保留），旧 worker 中的任务会被取消，旧 runtime 的回复不会继续发送；
  - 重载结果稍后用 `/qqagent status`、或控制台 `QQAgent started: ...` / 错误日志确认。
  - 网关关闭是异步的；重载线程会短暂等待后建立新连接，通常无需手动干预。
- `kb` / `kb list`：显示知识库摘要/每个知识库的 id、名称、角色、条目数、简介和最近一次加载的警告（最多 8 条）。`kb reload` 只重载知识库快照，不重连网关、不清会话，适合改完 `config/qqagent/kb` 后立即生效；`kb create <id> <名称>` 写入新的 `base.json` 骨架并提交知识库重载。知识库解析失败只产生警告并跳过坏条目/坏库，不会让 bot 离线；全量 `reload` 仍会因配置/提示词/认证文件解析失败而保留旧 runtime。

## 构建与运行

```powershell
$env:JAVA_HOME = 'D:\Java\jdk-25.0.4.1+1'
$env:GRADLE_USER_HOME = 'D:\Gradle\home'
cd D:\COSMOS\SMP\mods\QQAgent
.\gradlew.bat build
```

产物：`build/libs/QQAgent-0.6.2.jar`。

- `deployToTestServer` 把 jar 复制到共享的 `server/26.4-fabric-localtest/mods/`，**不会重启服务器**。本地测试服被其他会话使用时应先确认再重启。
- 同一 mod id 不能同时存在两份 jar：替换版本前先停服并删除旧的 `QQAgent-*.jar`（运行中的服务端会锁住旧 jar；Windows 上无法在运行时替换）。
- 正式服只在明确授权后部署；部署后需要重启服务器才会加载新 mod。
- 首次启动后编辑 `config/qqagent.json`，填好凭据/模型后再用 `/qqagent reload` 或重启。

## 收到消息后的流程

1. QQ 网关发来 `GROUP_AT_MESSAGE_CREATE`；
2. 检查群白名单（留空则接受并记录 openid）、按 `msg_id` 去重；
3. 限流通过后投递到容量 32 的单线程队列 `QQAgent-Worker`；队列满/限流丢弃并计数；
4. AgentLoop 把当前消息与同用户短期上下文交给模型，模型可返回原生 `tool_calls`；
5. ToolExecutor 校验参数，将工具放到 server thread 执行（单次超时 2 秒），把 JSON 工具结果作为 role:"tool" 消息回给模型；最多 4 步/4 次工具调用；
6. 模型给出最终文本后，清洗（颜色码/控制字符/URL）并按 `llm.maxReplyCodePoints` 拆成最多 5 条（句末优先，`msg_seq=1..N`），以 `POST /v2/groups/{group_openid}/messages` + `msg_id` 被动回复；超过 5 条的部分省略并在最后一条标出 `…（后续内容过长，已省略）`；
7. 模型调用、解析、工具或超时出错时回复保守的“助手暂时不可用，请稍后再试。”，不会编造服务器数据。

当前实现不做 `!online` 之类的确定性命令快路径；在线人数等由模型调用 `get_server_status` 获取后作答。模型没有工具之外的服务器访问能力。

## 线程与安全边界

- `QQAgent-Worker`：单线程、有界队列 32，只运行 Agent/LLM 逻辑；重载时 shut down。
- `QQAgent-Gateway`：连接/心跳/重连调度。
- `QQAgent-Send`：串行发送 WebSocket 帧，避免 JDK WebSocket 并发 send。
- `QQAgent-Lifecycle`：启动/重载/关闭 runtime；`/qqagent reload` 不占用服务器主线程。
- Minecraft 主线程：仅执行工具（读取玩家列表/TPS、执行已授权游戏指令等）；工具必须快，不能等待模型或网络。
- 入口只处理 `GROUP_AT_MESSAGE_CREATE`，不处理群全量消息或 C2C。
- 工具是启动时注册的固定白名单；模型不能动态注册工具。默认只有只读状态/玩家工具；`execute_game_command` 必须显式开启并配置命令白名单，普通请求只能执行配置中的固定命令模板；只有已认证 QQ 用户显式 `/sudo` 才允许该轮改用 `command` 字段执行白名单外命令。没有文件、Shell、任意网络工具。
- `request_qq_auth` 只生成待批准回执，不能自行授予角色；批准路径是仅控制台/RCON 的 `/qqagent auth`。认证文件 `config/qqagent/auth.json` 保存 QQ 组/成员 openid 与角色，和 Minecraft OP/玩家身份无关。
- `request_qq_bind` 只生成待批准回执，不能自行绑定；批准路径是玩家本人在游戏内执行的 `/qqagent bind`（仅真实玩家，无需 OP；控制台/命令方块不行）。绑定文件 `config/qqagent/bindings.json` 保存 QQ 组/成员 openid 与游戏账号 UUID/名字，不授予任何游戏权限；一个游戏账号只能绑定一个 QQ 身份，一个 QQ 身份可绑定多个游戏账号。
- `AgentModel` 保留并原样回放 assistant tool-call 消息（含可能的 reasoning 字段），工具结果最多回填到模型，不单独发 QQ。
- 默认的 Minecraft 日志不写 QQ 消息文本（只写消息 id、群 openid、认证成员 openid 和错误摘要）；详细日志文件（`agent.detailedLog`，默认写入 `logs/qqagent-detailed.log`）为调试用途会记录消息文本、提示词、模型回复与工具参数/结果，注意不要公开分享该文件；token、secret、API key 不写入任何日志。
- 会话按 `(group_openid, member_openid)` 隔离，只保存 user/assistant 最终文本；不把工具流量保存到历史；会话不持久化到磁盘。

## 网络出口判断

本机日志和云服日志都显示有 HTTPS 出向（本机 ZstdNet 成功访问 `sessionserver.mojang.com`；云服 SkinsRestorer 版本检查成功），但这**不能证明**云服到 QQ 的 token/REST/WSS 和 IP 白名单都可用。最终要看部署后 `/qqagent status` 的 `gateway`/`lastError` 及日志。`api.github.com` 本机失败也不能作为整体出口失败的证据（hosts 有额外映射）。

## 类似实现（2026-12-18 检索）

没有找到一个同时满足“26.4 Fabric 服务端 + QQ 官方 Bot API 直连 + @→LLM + 查在线”的现成 mod。最接近的参考：

- **HuHoBot PenguinClient-Fabric**：直接接 QQ 官方网关，有群管理/权限/白名单命令；Fabric 26.x 有 `mc26.2.jar`（Java 25）声明，未确认 26.4；未发现 @→LLM 对话能力，有可选的 OpenAI 兼容敏感词二审；AGPL-3.0。<https://github.com/HuHoBot/PenguinClient-Fabric>。
- **HuHoBot PenguinAgent**：QQ 官方 Bot + 插件内 LLM Agent（工具调用、人工审批、上下文压缩），但只支持 Spigot/Paper/Folia，无 Fabric；AGPL-3.0。<https://github.com/HuHoBot/PenguinAgent>。
- **mc-ai-chat + dsh-mc-server-ops**：Fabric 26.1–26.3（未确认 26.4），外部 DSH Agent 处理 LLM，QQ 由 DSH 官方插件接入；MIT。最接近“mod 只做游戏侧、Agent 在外部”的架构。<https://github.com/mogutofu/dsh-mc-ai-chat>、<https://github.com/mogutofu/dsh-mc-server-ops>。
- **KuroBridge PureJE**：Fabric 26.1+，连接外部机器人框架，无 LLM，不直连官方 QQ；MIT。<https://github.com/Kuro-Bridge/PureJE>。
- **OnebotConnect**：Fabric/NeoForge OneBot v11 连接器，支持 26.1.2、计划 26.2+，无 LLM；MIT。<https://github.com/HatsukiYukina/OnebotConnect>。
- **OneBot 生态现状**：NapCatQQ 仓库已只剩 README（2026-12-18 检查），Lagrange V1 已 sunset；不建议把正式服建立在真实 QQ 号协议端上。

本项目只用 JDK 内置 HTTP/WebSocket 和 Minecraft 自带 Gson，不依赖上述项目代码。

## 验证状态（2026-12-18）

- `gradlew.bat test` 通过（78 个测试）；在原有覆盖（AgentLoop、ToolExecutor 参数/超时、OpenAI 原生 tool_calls 解析、ConversationStore、RateLimiter、提示词文件、游戏命令白名单、QQ 认证/回执持久化、`/sudo` 流、认证/未认证系统身份备注、Fabric 命令树注册、SerializableArgument、模拟 QQ 网关）基础上，新增知识库测试（frontmatter/指令根/别名解析、重复/损坏条目跳过、默认知识库释放、热重载、新建知识库、knowledge_list/read 截断与已读标记、`execute ... run ...` 内外层指令根检查、WorldEdit `//` 指令保留、`/qqagent kb` 命令树注册与参数序列化，以及未知知识库搜索校验）和 QQ 绑定测试（回执/过期/持久化、一个 QQ 绑多个游戏号、一个游戏号只能绑一个 QQ、覆盖更新、`request_qq_bind` 工具、绑定注入身份备注、`/qqagent bind` 命令节点与玩家专属谓词）。
- **0.5.0 知识库**：默认附带 `mc-common`（12 条）、`mc-commands`（256 条指令条目：103 原版根 + 130 WorldEdit 指令组 + 23 mod/自研指令）、`server`（11 条，由服主逐条审批；服务器规则条目因未定暂未加入）。`KnowledgeBaseStoreTest.seedsBundledDefaultsWhenKnowledgeDirectoryIsMissing` 会释放并校验全部默认条目且断言无警告。
- v0.1 的本地真实 QQ 联调已通过；v0.2.0 已在本地测试服加载运行（日志显示 0.2.0，网关 READY）。
- **0.4.0/0.4.1 启动失败记录**：
  - 0.4.0：Fabric 命令 API 拒绝自定义 lambda 形式的 `requires` 谓词（`Unsupported predicate ... use vanilla's PermissionProviderCheck or fabric's PermissionPredicates instead`）；0.4.1 改用 `PermissionPredicates.custom` + `PermissionContext.COMMAND_SOURCE_STACK`。
  - 0.4.1：Fabric 命令 API 又拒绝了 Brigadier `StringArgumentType.word()`（`Invalid argument type: string()`）；26.4 的参数类型需要是 `SerializableArgument`，改为原版 `StringArgument.word()` / `StringArgument.getString()`。
  - 0.4.2 增加回归测试：bootstrap 后注册 `/qqagent` 命令树，断言 `CONSOLE_ONLY` 是 `FabricPermissionCommandCheck`，并确认 `code`/`role` 参数可被 `SerializableArgument.castOrThrow` 接受。
  - 这两个失败都发生在服务端启动/命令树校验阶段，纯业务单测不会触发。我此前只确认 jar 可编译、普通单测通过和 localtest jar 已替换，没有真正启动服务端，导致连续漏检。
- v0.5.0 已通过 `gradlew.bat test`（69 个测试）并构建；服务端命令树注册和知识库工具的实际运行尚未在重启后的 26.4 服务端上验证（本地测试服是共享资源，不擅自重启）。v0.4.3 的旧联调状态：控制台认证、`/sudo` 白名单外执行以及 0.3.0 的提示词 reload/execute_game_command 真机执行仍待验证。
- v0.6.0 已通过 `gradlew.bat test`（78 个测试）并构建；QQ 绑定（`request_qq_bind` 工具、游戏内 `/qqagent bind` 无需 OP、身份备注中的绑定信息）尚待重启后的 26.4 服务端与真实 QQ 群联调验证。
- v0.6.2（2026-12-18）：配置项补齐：`llm.maxOutputTokens`（即 `max_tokens`）、`llm.disableThinking`（思考开关）、`llm.reasoningEffort`（思考强度，原样发送 OpenAI 兼容的 `reasoning_effort`，支持 none/minimal/low/medium/high/xhigh/ultra/max；空=不发送；`disableThinking=true` 时不发送 effort）。DeepSeek 官方文档（[思考模式](https://api-docs.deepseek.com/zh-cn/guides/thinking_mode/)）载明 `deepseek-flash` 默认开启思考、effort 默认 high，映射 minimal→low、medium/xhigh→high、ultra→max、none=关闭；本机实测 `reasoning_effort:"none"` 可关闭思考。93 个测试通过（新增 reasoningEffort 请求体/优先级/归一化测试）。
- v0.6.1（2026-12-18）：修复回复被截断/丢失。① `deepseek-flash` 是思考模型，`reasoning_content` 的 token 也计入 `max_tokens`（实测 512 时一次简单问答的推理就占 136 token，正文会被截断；预算耗尽时正文为空，最终回复落到“助手暂时不可用”，即 `/sudo` 执行成功但回复丢失的现象）。新增 `llm.maxOutputTokens`（默认 2048）与 `llm.disableThinking`（请求附加 `thinking:{"type":"disabled"}`，实测 `deepseek-flash` 有效、不再返回 reasoning），并对 `finish_reason=length` 记警告、非空正文补 `…`、空正文报错提示。② 最终回复清洗后不再无声截断，改为按句末/逗号/空格边界拆成最多 5 条被动回复（`msg_seq` 1..5），仍超出时最后一条以 `…（后续内容过长，已省略）` 结尾。③ 新增 `agent.detailedLog` / `agent.detailedLogFile`（默认开启，`logs/qqagent-detailed.log`）详细日志文件：记录消息文本、提示词、模型请求/响应（usage、reasoning、finish_reason）、工具参数/结果、回复分段与发送结果、丢弃/错误。`gradlew.bat test` 89 个测试通过；0.6.1 jar 已同步到 localtest mods（旧 0.6.0 已删），**需重启服务端加载**；localtest `config/qqagent.json` 已加 `maxOutputTokens: 2048`、`disableThinking: true`、`detailedLog: true`。
- 写这份文档时，本地测试配置已启用 `execute_game_command`、`request_qq_auth`（`request_qq_bind` 未显式写入配置，按默认 `true` 生效），白名单初始只有 `list`、`time_query`（26.4 的 `time query` 子参数已从 `daytime` 改为 `time`，配置示例已更新为 `time query time`）；`say` 等示例在 `examples/qqagent.example.json` 中，需你确认后加入。没有生成/批准任何认证或绑定记录，`auth.json`、`bindings.json` 初始不存在。

## 已知限制 / 下一步

- 只处理 @ 消息和被动回复；主动播报/群全量聊天桥接不在本版本；
- 模型输出可能仍需人工观察和 prompt 调优；
- `execute_game_command` 普通模式按配置白名单执行；已认证 QQ 用户使用 `/sudo` 后可在该轮执行白名单外命令，没有逐命令二次确认或回滚；命令在 server thread 上同步执行，白名单/`/sudo` 里不要放慢命令；
- QQ 认证没有撤销命令，需要手动编辑 `config/qqagent/auth.json`；认证身份按群+成员隔离，不跨群；待处理回执在 reload/重启时丢失；
- QQ 绑定同样没有解绑/撤销命令，需要手动编辑 `config/qqagent/bindings.json`（一个游戏账号只能有一条记录）；绑定回执在群回复中可见，同群成员在有效期内可抢先绑定（不授予权限），需要严格管控时请改为仅在可信群内使用或及时清理；
- 模型/网关使用单 worker 和队列，慢模型会排队；将来再按 session 串行化扩线程；
- 网关重连使用 Identify 而非 Resume，短时断线可能漏事件；
- 其他动作类工具（踢人、白名单增删等）尚未作为独立工具实现；
- 重载后短期会话和限流器窗口状态清空；累计 `rateLimited`/`queueDropped` 计数保留，供运维观察。
- 知识库是人工维护的本地文件，模型没有写入/联网抓取工具；内容会随 Minecraft/mod 版本变化，需管理员定期对照 Wiki/README/Modrinth 更新。`requireReadBeforeCommand` 开启时，`mc-commands` 缺少某指令根会让该指令一律无法执行（包括 sudo），这是有意的安全默认；新增 mod/白名单指令时必须同步补 `.md` 条目。自动热重载有 1 秒节流，写文件过程中可能短暂读到半更新内容；生产环境建议改完文件后执行 `/qqagent kb reload` 并看警告。服务器规则条目尚未定稿，未加入默认 `server` 知识库。

参考研究：[服务端mod实现QQ机器人可行性研究](../../docs/服务端mod实现QQ机器人可行性研究.md)。本 mod 使用 MIT 许可证。
