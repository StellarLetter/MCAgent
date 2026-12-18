# QQAgent（最小验证版）

Minecraft **26.4 / Fabric 服务端**上的轻量 QQ 群 @ 助手：

> 下一阶段 Agent 框架方案（v0.2）：[docs/agent-framework.md](docs/agent-framework.md)

1. 通过**独立 QQ 机器人**的官方 Bot API（WebSocket）接收 `GROUP_AT_MESSAGE_CREATE`；
2. 把 @ 消息交给一个 OpenAI 兼容的大模型；
3. 模型只判断两类意图：
   - 是否为“查询服务器当前在线人数”；是 → **由服务端读取真实玩家数**并回复“当前在线 N 人。”；
   - 否则 → 使用模型起草的一句简短中文回复；
4. 通过 QQ 被动回复接口（`msg_id`）发回群聊。

**LLM 调用、QQ 网络 I/O 全部在独立线程中运行**，Minecraft 服务端主线程只负责把玩家数读取任务投递回服务端线程并等待结果（3 秒超时）。不阻塞主线程，不安装客户端 mod。

## 状态

`0.1.0` 是最小验证版，只实现上面这一条链路。没有实现：C2C 私聊、群全量消息转发、主动消息、游戏聊天桥接、媒体、上下文/会话记忆、工具调用、远程管理指令。

## 前置条件

- Minecraft 26.4、Fabric Loader 0.20.1+、Fabric API 0.169.4+26.4、Java 25；
- 一个**独立的 QQ 官方机器人**（不要与 DSH 当前使用的 COSMOS 共用，同一个 bot 不要开两个网关连接）；
- 机器人需要能加入目标 QQ 群。个人主体的机器人不能公开添加，创建者必须自己可操作群（你是群主/管理员）；
- 机器人需要具备群聊事件/群消息权限；
- 一个 OpenAI 兼容的模型接口（默认 `https://api.deepseek.com`，`deepseek-chat`）。也可以填本机/其他兼容服务，但 Minecraft 服务端要能访问该地址。

**本最小验证只需要 @ 消息和被动回复，不需要群主开启“主动消息”或“全量消息”。** 本模组不会主动向 QQ 发 MC 聊天，因此也不消耗主动消息配额。

如果机器人管理端启用了 IP 白名单，要把 Minecraft 正式服的出口 IPv4 加进去。模型接口地址同样需要从服务端网络可达。

## 配置

第一次启动服务器后会在 `config/qqagent.json` 生成默认配置（安全默认：`enabled=false`）。编辑后再重启服务器：

```json
{
  "enabled": true,
  "appId": "<独立机器人的 AppID>",
  "appSecret": "<独立机器人的 AppSecret>",
  "tokenBase": "https://bots.qq.com",
  "apiBase": "https://api.sgroup.qq.com",
  "allowedGroupOpenIds": [],
  "llm": {
    "baseUrl": "https://api.deepseek.com",
    "apiKey": "<模型 API Key>",
    "model": "deepseek-chat",
    "timeoutSeconds": 20,
    "maxReplyCodePoints": 160,
    "maxInputCodePoints": 1200
  }
}
```

- `allowedGroupOpenIds`：目标 QQ 群的 **group_openid**（不是 QQ 群号，不同 bot 的 openid 不同）。留空表示“发现模式”：接受所有群，启动后会在日志里打印 `group_openid=...`，用 @ 消息触发一次即可看到；验证后强烈建议把它填进列表并重启。
- `appId/appSecret`、`llm.apiKey` 可分别用环境变量 `QQAGENT_APP_ID`、`QQAGENT_APP_SECRET`、`QQAGENT_LLM_API_KEY`（或 `DEEPSEEK_API_KEY`）提供。环境变量只在对应字段为空时使用。
- `tokenBase`：DSH 的内置 SDK 和本机实测使用 `https://bots.qq.com`；当前官方文档的 token 示例写 `https://api.bot.qq.com`。保留可配置；如果换域名，以实际可用为准。
- `apiBase`：生产环境默认 `https://api.sgroup.qq.com`；不要硬编码网关 URL，模组会从 `/gateway` 的返回值连接。
- `llm.baseUrl`：OpenAI 兼容 API 的 base（例如 `https://api.deepseek.com`、`http://127.0.0.1:11434/v1`）；模组自动追加 `/chat/completions`，也接受完整 endpoint。
- 配置文件含密钥，**不要提交到 git**。服务器的 `config/` 也应只让运行 Minecraft 的用户读取。

示例文件见 `examples/qqagent.example.json`。

## 构建与运行

```powershell
$env:JAVA_HOME = 'D:\Java\jdk-25.0.4.1+1'
$env:GRADLE_USER_HOME = 'D:\Gradle\home'
cd D:\COSMOS\SMP\mods\QQAgent
.\gradlew.bat build
```

产物：`build/libs/QQAgent-0.1.0.jar`。

- `deployToTestServer` 会把 jar 复制到共享的 `server/26.4-fabric-localtest/mods/`，**不会重启服务器**。本地测试服可能被其他会话使用，重启前先确认。
- 正式服只在你明确授权后才部署；部署后需要重启服务器才会加载新 mod。
- 首次启动后把生成的 `config/qqagent.json` 填好再重启，或先填配置再启动。

游戏内查询（需要 OP / GAMEMASTERS 权限）：

```
/qqagent status
```

输出包括：是否启用、网关是否 READY、队列长度、已发现的 group_openid、允许群数量、LLM 模型/base、是否配置了 appId/LLM key、最近连接错误。**不会显示 token/secret/appSecret。**

## 收到消息后的流程（便于排查）

1. QQ 网关发来 `GROUP_AT_MESSAGE_CREATE`；
2. 模组检查群白名单（留空时接受并记录 openid）、按 `msg_id` 去重、忽略 bot 消息；
3. 投递到一个容量 32 的单线程队列 `QQAgent-Worker`；队列满则丢弃并记录，不阻塞网关或主线程；
4. Worker 调模型；模型只返回 JSON：
   - `{"action":"online_count"}`：Worker 向服务端线程提交玩家数读取任务，结果用于回复；
   - `{"action":"reply","reply":"..."}`：使用模型的简短回复；
5. 清掉颜色码/控制字符/未报备 URL 等，按码点截断；
6. 用 `POST /v2/groups/{group_openid}/messages` + `msg_id` + `msg_seq=1` 被动回复。

模型调用失败或服务端玩家数读取失败时回复保守的“助手暂时不可用，请稍后再试。”，不会编造人数。回复失败只记录日志。

## 线程与安全边界

- `QQAgent-Worker`：单线程、有界队列（32），只运行 Agent/LLM 逻辑；
- `QQAgent-Gateway`：连接/心跳/重连调度；
- `QQAgent-Send`：串行发送 WebSocket 帧，避免 JDK WebSocket 并发 send；
- Minecraft 主线程：仅在 `server.execute(...)` 中读取 `getPlayerList().getPlayers().size()`；
- 入口只处理 `GROUP_AT_MESSAGE_CREATE`，不处理群全量消息或 C2C；
- 模型没有工具、没有文件/命令权限、没有会话历史；不会执行 QQ 消息里的指令；
- 模型输出强制经过 JSON 白名单动作解析；非 JSON/未知动作不会发送给 QQ；
- QQ 内容不写日志（只写消息 id、群 openid 和错误摘要）；token、secret、API key 不写日志；
- 未实现授权管理指令，不能在 QQ 里改配置、执行命令或控制服务器。

## 网络出口如何判断

本机（Windows）现有日志能证明至少部分出向 HTTPS 可用，例如 ZstdNet 的 premium 验证成功访问了 `sessionserver.mojang.com`；但这是**本机/本地测试服**的证据，不能证明云服到 `bots.qq.com`、`api.sgroup.qq.com` 的 443/WSS 也可用。SkinsRestorer 访问 `api.github.com` 失败也不代表整体出口被封（本机 hosts 另有 GitHub 映射）。

2026-12-18 读取云服 `logs/latest.log`：SkinsRestorer 15.12.7 启动时版本检查成功（`This is the latest version!`），而同一版本在本机日志中因 `api.github.com` 失败。这说明**云服至少有到 GitHub 的 HTTPS 出向**；但仍未验证 QQ 的 token/REST/WSS 域名，也未验证平台 IP 白名单。

结论：看其它 mod 的日志可以得到“存在外网 HTTPS 出向”的较强证据，但不能证明 QQ 的域名、IP 白名单、WSS 是否放行。最终要看 `QQAgent` 在云服启动后的日志和 `/qqagent status`；本模组的网关连接失败会把错误摘要放进 `lastError`，这是最直接的验证。

## 类似实现（2026-12-18 检索）

没有找到一个同时满足“**26.4 Fabric 服务端 + QQ 官方 Bot API 直连 + @ 消息调用 LLM + 查在线**”的现成 mod。最接近的参考：

- **HuHoBot PenguinClient-Fabric**：直接接 QQ 官方网关（AppID/Secret、group_openid、群事件），有群管理/权限/白名单命令；Fabric 26.x 版本有 mc26.2.jar（Java 25）声明，但本次未确认支持 26.4；**未发现 @→LLM 对话能力**，有可选的 OpenAI 兼容敏感词二审。AGPL-3.0。仓库：<https://github.com/HuHoBot/PenguinClient-Fabric>。
- **HuHoBot PenguinAgent**：QQ 官方 Bot + 插件内 LLM Agent（OpenAI 兼容、工具调用、人工审批、上下文压缩），但只支持 Spigot/Paper/Folia 1.20.5+，没有 Fabric 版。AGPL-3.0。仓库：<https://github.com/HuHoBot/PenguinAgent>。
- **mc-ai-chat + dsh-mc-server-ops**：Fabric 26.1–26.3（未确认 26.4）的 MC 聊天 mod，把消息发到外部 DSH Agent；QQ 由 DSH 的 QQ 官方插件接收，再调用同一个 Agent。MIT。架构上与本任务最接近的“外部 Agent + 轻量 mod”，但依赖 DSH 宿主。仓库：<https://github.com/mogutofu/dsh-mc-ai-chat>、<https://github.com/mogutofu/dsh-mc-server-ops>。
- **KuroBridge PureJE**：Fabric 1.20.1–1.21.11 / 26.1+ 服务端纯 Java WebSocket 服务端，接外部机器人框架；无内置 LLM，不直连 QQ 官方 API。MIT。仓库：<https://github.com/Kuro-Bridge/PureJE>。
- **OnebotConnect**：Fabric/NeoForge OneBot v11 客户端，公开说明支持 26.1.2、计划 26.2+；无 LLM。MIT。仓库：<https://github.com/HatsukiYukina/OnebotConnect>。
- **DuoplySCQ**：早期 Fabric + NapCat（OneBot）+ DeepSeek 的“单 mod 做 QQ+LLM”雏形，已停更，版本较旧，仅作思路参考。
- **OneBot 生态现状**：NapCatQQ 仓库已只剩 README（2026-12-18 检查），Lagrange V1 已 sunset；不建议把正式服方案建立在真实 QQ 号协议端上。

本项目只用 JDK 内置 HTTP/WebSocket 和 Minecraft 自带 Gson，不依赖上述项目代码，因此不涉及直接复制第三方许可代码。

## 验证状态（2026-12-18）

- `gradlew.bat build` 通过；19 个 JUnit 测试全部通过（含一个本地假 RFC 6455 网关，实际走通 Hello → Identify → READY → GROUP_AT_MESSAGE_CREATE → 回调）。
- 尚未用真实 QQ 群/真实模型做端到端验证：需要先创建独立机器人并填入 AppID/Secret、模型 API key；本会话没有重启共享测试服。
- 真实环境第一步：部署后看 `/qqagent status` 的 `gateway`/`lastError`；若是 IP 白名单或云服出口问题，会在 token/gateway 连接阶段直接报错。

## 已知限制 / 下一步

- 只处理 @ 消息和被动回复，无法主动播报游戏事件；如果需要“玩家进退服通知”，要另做主动消息并申请群主开启主动发言、处理 20 条/分/群与 1000 条/日/群额度；
- 模型为单次分类/起草，不保留会话历史，也不执行工具；
- 没有 `/qqagent reload`，改配置需要重启服务器；
- 网关使用 Identify 重连而非 Resume；短时断线可能漏掉事件；
- 没有速率限制/每用户冷却（只有单线程 + 队列 + 去重），高频刷屏时消息会排队或丢弃；
- 没有针对模型的提示注入测试；模型只被允许返回“在线人数意图/短回复”，但正式使用前仍建议加限流、内容审核和更严格的提示；
- 类似实现多未声明 26.4；本项目在 26.4 上按最新 Fabric API 编译，但真实 QQ 联调仍需要独立机器人凭据。

参考研究：[服务端mod实现QQ机器人可行性研究](../../docs/服务端mod实现QQ机器人可行性研究.md)。本 mod 使用 MIT 许可证。
