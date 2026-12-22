# 群全量消息与主动激活（0.10.0）

MCAgent 0.10.0 新增两条能力：保存群内全量消息（`GROUP_MESSAGE_CREATE`），以及用大模型判断消息是否提到机器人、命中后发起一轮主动激活并由模型决定是否发送 QQ 主动消息。@ 机器人与被动回复的原有流程不变。

## 1. 平台前提

- 群主需要在 QQ 客户端为机器人打开「接收群内全部消息」，机器人才能收到 `GROUP_MESSAGE_CREATE`；
- 要让模型发言，群主还需要打开「主动在群聊内发言」；
- 官方事件文档：[群消息（全量模式）](https://bot.q.qq.com/wiki/develop/api-v2/autogen/event/group_message_create.html)、[群@机器人消息](https://bot.q.qq.com/wiki/develop/api-v2/autogen/event/group_at_message_create.html)；主动消息限额：[消息收发概述](https://bot.q.qq.com/wiki/develop/api-v2/server-inter/message/overview.html)。

`groupMessages.enabled` / `activation.enabled` 只是 mod 侧开关，不能替代平台授权：

- 未开「接收群内全部消息」：收不到全量事件，`/mcagent status` 的 `received` 不增长，只有 @ 消息照常工作；
- 未开「主动在群聊内发言」：发送失败会返回 `40034105`，记录在 `proactive` 的 `lastError`；超频为 `40034100`。

两类事件共用 `GROUP_AND_C2C_EVENT`（`1 << 25`），网关 Identify 不需要改。

## 2. 全量消息落盘

- 入口：`QQGatewayClient` 处理 `GROUP_MESSAGE_CREATE`（字段与 @ 事件一致，`content` 保留 `<@member_openid>` / `<@all>`），交给 `MCAgentServer.onFullMessage`。其中 `mentions[].is_you=true` 的消息（QQ 0.14.0 起的新协议把群 @ 也推成这个事件）会同时按 @ 直接轮处理：正文去掉机器人自己的标签，仍写入全量存储作上下文，但因已按 @ 处理而不参与激活判断。
- 过滤：沿用 `allowedGroupOpenIds`（留空为发现模式）；`author.bot=true` 的机器人消息被丢弃；空内容不参与判断；同一消息 id 只存一次。
- 存储：`plugins/MCAgent/group-messages/<group_openid>.jsonl`，每行一条：

```json
{"id":"...","group_openid":"...","member_openid":"...","nickname":"群友","content":"...","timestamp":"...","received_at":1766150000000}
```

- 条数：`groupMessages.maxMessages`（默认 500，范围 20–10000）是**每个群**在内存和磁盘上同时保留的最大条数；超过时删除最旧的并按临时文件 + 原子移动重写文件。
- 启动或 `/mcagent reload` 后第一次访问某群时读回文件，跳过损坏行、去重并裁剪到上限；解析失败只产生警告，不会让 bot 离线。
- 文件是运行数据，含 QQ 消息文本与 OpenID：不要提交、不要公开分享；它与 `logs/mcagent-detailed.log` 同属隐私数据。

## 3. 主动激活

`groupMessages.activation.enabled=true`（且 `groupMessages.enabled=true`）时：

1. 新消息在 `MCAgent-GroupMessages` 线程上写入存储，并按群放入缓冲；
2. 每 `batchSeconds`（默认 10 秒）对每个有新消息的群做一次判断；没有新消息时不调用模型，窗口内最多判断 50 条新消息（超出时最旧的只保存不判断，记 `full-message-overflow` 日志）；
3. 判断请求使用同一套 `llm` 配置（共享 API key 与模型），不带工具，输入是机器人称呼（顶层 `botNames`，默认 `["MCAgent"]`）+ 最近 12 条上下文（`new=false`）+ 本批新消息（`new=true`）。提示明确要求不要把 `<@...>` 当作机器人（@ 机器人的消息由系统单独处理，不作为候选出现）、讨论机器人话题不算、拿不准不算，只输出 `{"ids":["..."]}`；
4. 模型失败或输出无法解析时不激活任何消息，只记 `judgeFailures` 与详细日志；
5. 已经按 @ 处理的消息 id（`GROUP_AT_MESSAGE_CREATE`，或 `GROUP_MESSAGE_CREATE` 且 `mentions[].is_you=true`）不参与激活（@ 消息走原流程并被动回复，即使网关两种事件都推送，也不会触发两轮）；
6. 命中的消息按顺序检查：同一消息不重复激活、同群 `cooldownSeconds`（默认 30 秒）、服务端群白名单、现有 `RateLimiter`（与 @ 消息共用冷却/每分钟限额）、`MCAgent-Worker` 队列容量；全部通过后投递一个主动轮次。

判断由时间窗口限流（每群最多每 `batchSeconds` 一次调用），活跃群也只会按窗口产生调用；判断调用同样消耗模型 token，不需要时把 `activation.enabled` 设为 `false`。

## 4. 主动激活轮次

- 在原有单线程 `MCAgent-Worker` 上执行，不新增模型并发；
- 身份备注、个人/群记忆、知识库、文件工作区等与普通轮次一致，按消息发送者的 QQ 身份取认证角色与绑定；
- **没有 `/sudo`**：即使原文以 `/sudo` 开头也不剥离、不授权，`AgentRequest.sudo=false`；系统提示追加【主动激活】规则块，说明本轮不是 @ 触发、没有 sudo；
- 工具与普通非 sudo 轮一致，另加仅在主动轮可见的 `send_group_message(text)`（`availableFor(request)` 要求 `request.proactive()`；`ToolExecutor` 对普通轮的直接调用也会拒绝）；
- **可以不发言**：最终文字不会发给群，只有模型调用 `send_group_message` 才真正发送；模型不调用即静默结束（仍可正常调用记忆等工具）；
- 发送目标群永远取自服务端请求，工具参数只有 `text`；文本经 `TextSanitizer` 清洗（保留 Markdown，去 URL/颜色码），模型用单独一行 `---` 决定分条、单条按 `llm.maxReplyCodePoints` 兜底拆分（最多 5 段），以 QQ Markdown（`msg_type=2`）发送，每段各自占一次主动消息额度；
- 只有实际发出了至少一段文本，才把「触发消息 → 已发送文本」写入该发送者的会话上下文并触发后台记忆维护；静默轮次不写 assistant 记录；主动轮次出错时只记日志，不向群里发“助手暂时不可用”。

## 5. 主动消息与本地额度

- `ProactiveSendTool` 调 `QQApiClient.sendGroupMessage(group, part, null, 0)`，请求体不带 `msg_id`/`msg_seq`，即 QQ 主动消息；
- 本地 `ProactiveMessageLimiter` 默认：Bot 30 条/分（未认证的安全值，认证账号可调到 60）、单群 20 条/分、单群 1000 条/日（上限与平台一致）；分钟窗口在内存，每日计数持久化到 `plugins/MCAgent/proactive-state.json`（按天清零，重启保留当日计数，分钟窗口重启后重置）；
- 本地额度用尽时工具返回错误结果，不发请求；`40034100`/`40034105` 等平台错误会写入 `lastError` 并返回给模型，让它停止重试；`/mcagent status` 显示 `proactive=sent=… denied=… lastError=…`；
- 没有自动回退到带 `msg_id` 的被动回复。

## 6. 配置

```json
"groupMessages": {
  "enabled": false,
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
```

- 旧配置缺少 `groupMessages` 时按默认值补齐（全关）；`/mcagent reload` 生效，重载会重建存储/激活服务并丢弃未判断的缓冲（消息本身已保存）；
- 数值超范围会被夹取：`maxMessages` 20–10000、`batchSeconds` 3–120、`cooldownSeconds` 0–600、`botPerMinute` 1–60、`groupPerMinute` 1–20、`groupPerDay` 1–1000；
- 机器人称呼统一由顶层 `botNames` 配置（去空、去重、最多 10 个，每个截到 40 字符，全部为空时回退为 `["MCAgent"]`）；0.12.0 起旧的 `activation.names` 已移除，QQ 判断器与游戏内 @ 使用同一份 `botNames`。
- 0.12.0 起游戏内非 @ 消息也使用 `activation.enabled`、`batchSeconds`、`cooldownSeconds`、主动额度与 `maxMessages`，其存储目录为 `plugins/MCAgent/game-messages/`；详情见 [game-chat.md](game-chat.md)。

## 7. 线程与状态

- `MCAgent-GroupMessages`（新增，单线程、低优先级）：写文件、读取上下文、调用判断模型；网关回调只把消息 `offer` 到它的队列，不阻塞网关线程；
- `MCAgent-Worker`：主动激活轮次、模型工具调用、`send_group_message` 的网络发送（该工具声明 `runsOnServerThread()=false`）；
- Minecraft 主线程：不参与上述任何一步；
- `/mcagent status` 新增：

```
groupMessages=on stored=<磁盘条数> groups=<有文件的群数>
activation=on received=<收到的全量消息> judgeCalls=<判断调用> judgeFailures=<失败> triggered=<已激活>
proactive=sent=<已发段数> denied=<本地额度拒绝> lastError=<平台/本地错误>
```

## 8. 验证

- `gradlew.bat test`（159 个测试）覆盖：全量事件解析（含 timestamp、`<@...>` 标签）、全量事件分发到独立处理函数、JSONL 去重/每群条数上限/重载恢复/坏行跳过/非安全群 id 哈希、判断输出解析（代码块、前后缀文本、空数组、坏输出）、仅命中新消息、@ 消息不参与判断、同群冷却、判断失败不激活、主动工具仅在主动轮可用、文本清洗/分段/空文本、不带 `msg_id` 的请求体、本地额度（Bot/群分钟、群每日、持久化）、平台错误码回传、主动轮次只记录实际发出的文本、静默轮次不留历史、普通轮隐藏发送工具、配置默认与夹取。
- 未在真实 QQ 群联调（需要群主打开平台开关并在运行中的服务端加载 0.10.0 jar）；本仓库测试不启动 Minecraft 服务端。

## 9. 已知限制

- 判断为“批量 + 时间窗口”，触发有最多约 `batchSeconds` 的延迟；
- 判断与普通轮次共用模型配置，不能单独指定更便宜的模型；
- 只处理非机器人作者的群消息；自身消息不会再次触发；
- 全量消息只保存、不提供模型读取工具；`/mcagent status` 只显示数量统计，查看消息内容需直接读 `plugins/MCAgent/group-messages/` 下的 JSONL 文件；
- 多实例/多 bot 时本地分钟额度各自计数，最终仍以平台 `40034100` 为准；
- 网关断线期间的消息依赖 QQ 侧重推，本 mod 没有主动拉取历史消息的接口。
