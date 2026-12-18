# QQAgent

Minecraft **26.4 / Fabric 服务端**上的轻量 QQ 群 @ 助手：

> Agent 框架方案与取舍：[docs/agent-framework.md](docs/agent-framework.md)

## 当前版本（0.3.0）

- 独立 QQ 官方机器人，WebSocket 接收 `GROUP_AT_MESSAGE_CREATE`；
- 一次 QQ 消息进入 **单 worker 线程** 的 AgentLoop，模型通过 **原生 OpenAI tool calling** 调用服务器工具；
- 只读工具：
  - `get_server_status`：在线人数、最大人数、TPS、MSPT、运行时长；
  - `list_players`：在线玩家名（不返回 UUID、IP、坐标、背包）；
- **`execute_game_command`**：执行 `config/qqagent.json` 中 `agent.gameCommands.commands` 白名单里的 Minecraft 指令；工具默认不启用，且不能执行白名单外的命令；
- 系统提示词和用户消息模板独立为 `config/qqagent/system-prompt.txt`、`config/qqagent/user-message.txt`；修改后 `/qqagent reload` 生效；
- 模型最终回复以 `msg_id` 被动回复，一条消息最多一条最终回复；
- 按 `(group_openid, member_openid)` 保留最近 8 条消息（4 轮）的短期上下文，TTL 10 分钟、最多 256 个 session；只在内存，不持久化、不混用户；
- 限流：3 秒冷却、6 次/分/用户、12 次/分/群；worker 队列 32；
- `/qqagent reload`：异步重新读取配置与提示词、重建模型/工具/会话并重连 QQ 网关，不阻塞服务器主线程；
- 工具执行一律通过 `server.execute(...)` 回到 Minecraft 主线程；模型/QQ 网络不占主线程。

## 非目标

没有实现：C2C 私聊、群全量消息、主动消息/游戏事件播报、游戏聊天桥接、媒体收发、任意 console 命令/Shell、跨重启持久记忆、多 agent、DSH/外部 Agent 依赖。`execute_game_command` 不是“任意命令执行器”：它只能执行管理端在配置中列出的命令模板。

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
    "maxReplyCodePoints": 160,
    "maxInputCodePoints": 1200
  },
  "agent": {
    "maxSteps": 4,
    "maxToolCalls": 4,
    "requestTimeoutSeconds": 30,
    "toolTimeoutSeconds": 2,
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
      "execute_game_command": false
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
- 旧的 v0.1 配置缺少 `agent` 段时会自动使用默认值；`agent.maxSteps` 等会被限制在安全范围内。
- 配置文件含密钥，**不要提交到 git**。

### 提示词文件

提示词不写死在代码里，位于：

- `config/qqagent/system-prompt.txt`：系统提示词；
- `config/qqagent/user-message.txt`：用户消息模板，必须包含 `{message}`，可使用 `{nickname}`。

文件不存在时自动生成默认内容；修改后执行 `/qqagent reload`（或重启）生效。用户消息模板采用一次替换，不会递归展开用户输入里的占位符。系统提示词为空、用户模板缺少 `{message}` 时，reload 会保留旧 runtime 并在日志中报错。

### execute_game_command 白名单

`agent.tools.execute_game_command` 默认 `false`。开启前请先配置 `agent.gameCommands.commands`；白名单为空时不会注册工具。每条命令包含：

- `id`：模型在工具参数中使用的命令 id，必须唯一；
- `description`：模型看到的说明；
- `command`：固定命令模板，以字面命令名开头，例如 `list`、`say {message}`、`time query daytime`；
- `arguments`（可选）：模板中 `{name}` 占位符的参数定义，支持 `string`、`integer`、`number`、`boolean`；可设置 `minLength`、`maxLength`、`min`、`max`、`pattern` 与说明。

模型只能传 `id` 和 `arguments` 对象，不能传完整命令字符串。字符串参数会拒绝控制字符、双引号和反斜杠，并按长度/正则校验；命令模板的命令根必须是字面量。工具把命令放到 server thread，通过 Minecraft 服务端控制台权限执行，返回 `success`、`result` 与捕获到的文本 output。**白名单命令以最高服务端权限运行；不要加入 stop、op、execute、function、whitelist 等危险命令，除非你明确希望 QQ 群可以调用它们。** 当前版本不提供管理员 OpenID、二次确认或回滚。

示例文件见 `examples/qqagent.example.json`。

## 管理命令（需要 OP / GAMEMASTERS）

```
/qqagent status
/qqagent reload
```

- `status`：显示 enabled、运行状态、网关是否 READY、队列、已发现/允许的群、模型、工具列表、session 数量、限流/丢弃计数、重载次数、最近网关错误。不会显示 token/secret/appSecret。
- `reload`：提交一个后台重载任务，立即返回，不阻塞主线程。它会重新读取 `config/qqagent.json` 和两个提示词文件，必要时停掉旧网关、创建新 runtime 并重连。
  - 配置文件解析失败时**保留旧 runtime**，不会让 bot 因一次保存错误直接离线；
  - 新配置 `enabled=false` 或凭据为空时会停掉旧 runtime；
  - 重载会清空短期会话和限流状态，旧 worker 中的任务会被取消，旧 runtime 的回复不会继续发送；
  - 重载结果稍后用 `/qqagent status`、或控制台 `QQAgent started: ...` / 错误日志确认。
  - 网关关闭是异步的；重载线程会短暂等待后建立新连接，通常无需手动干预。

## 构建与运行

```powershell
$env:JAVA_HOME = 'D:\Java\jdk-25.0.4.1+1'
$env:GRADLE_USER_HOME = 'D:\Gradle\home'
cd D:\COSMOS\SMP\mods\QQAgent
.\gradlew.bat build
```

产物：`build/libs/QQAgent-0.3.0.jar`。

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
6. 模型给出最终文本后，清洗（颜色码/控制字符/URL/超长）并以 `POST /v2/groups/{group_openid}/messages` + `msg_id` + `msg_seq=1` 被动回复；
7. 模型调用、解析、工具或超时出错时回复保守的“助手暂时不可用，请稍后再试。”，不会编造服务器数据。

当前实现不做 `!online` 之类的确定性命令快路径；在线人数等由模型调用 `get_server_status` 获取后作答。模型没有工具之外的服务器访问能力。

## 线程与安全边界

- `QQAgent-Worker`：单线程、有界队列 32，只运行 Agent/LLM 逻辑；重载时 shut down。
- `QQAgent-Gateway`：连接/心跳/重连调度。
- `QQAgent-Send`：串行发送 WebSocket 帧，避免 JDK WebSocket 并发 send。
- `QQAgent-Lifecycle`：启动/重载/关闭 runtime；`/qqagent reload` 不占用服务器主线程。
- Minecraft 主线程：仅执行工具（读取玩家列表/TPS 等）；工具必须快，不能等待模型或网络。
- 入口只处理 `GROUP_AT_MESSAGE_CREATE`，不处理群全量消息或 C2C。
- 工具是启动时注册的固定白名单；模型不能动态注册工具。默认只有只读状态/玩家工具；`execute_game_command` 必须显式开启并配置命令白名单，只能执行配置中的固定命令模板。没有文件、Shell、任意网络、任意命令执行能力。
- `AgentModel` 保留并原样回放 assistant tool-call 消息（含可能的 reasoning 字段），工具结果最多回填到模型，不单独发 QQ。
- QQ 内容不写日志（只写消息 id、群 openid 和错误摘要）；token、secret、API key 不写日志。
- 会话按 `(group_openid, member_openid)` 隔离，只保存 user/assistant 最终文本；不把工具流量保存到历史；不持久化到磁盘。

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

- `gradlew.bat test` 通过（42 个测试）；覆盖 AgentLoop（工具调用、多步上限、记忆）、ToolExecutor 参数/超时、OpenAI 原生 tool_calls 解析、ConversationStore、RateLimiter、提示词文件、游戏命令白名单与模拟 QQ 网关等。
- v0.1 的本地真实 QQ 联调已通过；v0.2.0 已在本地测试服加载运行（日志显示 0.2.0，网关 READY）。v0.3.0 已放入 `localtest/mods`，尚未启动 0.3.0 联调；提示词 reload 和 `execute_game_command` 真机执行待验证。
- 写这份文档时，本地测试配置已启用 `execute_game_command`，白名单初始只有 `list`、`time_query`；`say` 等示例在 `examples/qqagent.example.json` 中，需你确认后加入。

## 已知限制 / 下一步

- 只处理 @ 消息和被动回复；主动播报/群全量聊天桥接不在本版本；
- 模型输出可能仍需人工观察和 prompt 调优；
- `execute_game_command` 只按配置白名单执行，没有管理员 OpenID、二次确认或回滚；命令在 server thread 上同步执行，白名单里不要放慢命令；
- 模型/网关使用单 worker 和队列，慢模型会排队；将来再按 session 串行化扩线程；
- 网关重连使用 Identify 而非 Resume，短时断线可能漏事件；
- 其他动作类工具（踢人、白名单增删等）尚未作为独立工具实现；
- 重载后短期会话和限流器窗口状态清空；累计 `rateLimited`/`queueDropped` 计数保留，供运维观察。

参考研究：[服务端mod实现QQ机器人可行性研究](../../docs/服务端mod实现QQ机器人可行性研究.md)。本 mod 使用 MIT 许可证。
