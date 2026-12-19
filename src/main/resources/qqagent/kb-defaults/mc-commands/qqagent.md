---
id: qqagent
title: /qqagent
summary: QQAgent 命令（查看状态、重载配置/知识库、批准 QQ 认证、绑定 QQ 与游戏账号、管理记忆）
command: qqagent
source: mods/QQAgent/README.md（自研 mod；2026-12-19 文件工作区、记忆）
tags: 自研, QQAgent, 管理, 指令
---
用途：QQ 群 @ 助手 QQAgent 的命令；管理子命令（status/reload/kb/memory）需要 OP（权限等级 2 / GAMEMASTERS），/qqagent auth 仅服务端控制台/RCON 可用，/qqagent bind 由需要绑定的游戏内玩家本人执行（不需要 OP）。
Java 语法：
- /qqagent status — 查看 enabled、运行状态、网关、队列、工具、知识库（bases/entries/warnings）、记忆、文件工作区、会话、认证管理员/待处理回执、限流/丢弃计数、重载次数和最近网关错误；不显示密钥。
- /qqagent reload — 异步重新读取 config/qqagent.json、提示词、auth.json、bindings.json、知识库与记忆，重建 runtime 并重连 QQ 网关；长期记忆保留，开启 agent.memory.session.persist 时会话记忆从磁盘恢复，否则清空短期会话；待处理认证/绑定回执和限流状态清空（已认证记录与绑定记录保留）。配置/提示词解析失败时保留旧 runtime。
- /qqagent kb — 知识库摘要（bases、entries、warnings、是否要求指令前必读、目录）。
- /qqagent kb list — 列出每个知识库的 id、名称、角色、条目数和简介。
- /qqagent kb reload — 只重载知识库快照，不重连 QQ 网关、不清空会话；改完 config/qqagent/kb 中的 .md / base.json 后可立即用。
- /qqagent kb create <id> <名称> — 新建一个空知识库骨架（写入 kb/<id>/base.json）并提交知识库重载；条目需要自行放入该目录的 .md 文件。id 只能用小写字母、数字、下划线和连字符。
- /qqagent memory — 查看记忆条目数（user/group）、用户数/群数、会话与摘要数量、后台记忆任务统计、配置开关和最近警告；需要 OP。
- /qqagent memory list [关键词] — 列出记忆条目（id、作用域、类型、正文、QQ openid、更新时间），可按关键词筛选；需要 OP。
- /qqagent memory forget <id> — 删除一条记忆；需要 OP。
- /qqagent memory purge <玩家名|group_openid|member_openid> [confirm] — 删除一个 QQ 身份的个人记忆及其作为作者的群记忆；玩家名按 QQ 绑定记录解析；不带 confirm 只预览数量；需要 OP。
- /qqagent memory reload — 只重读 memories.json / summaries.json，不重连 QQ 网关；需要 OP。
- /qqagent memory clear-sessions — 清空会话记忆与摘要，保留长期记忆；需要 OP。
- /qqagent auth <回执号> [owner|admin] — 仅服务端控制台/RCON 可执行；批准 QQ 用户的认证回执，不写角色时默认 admin。
- /qqagent bind <回执号> — 由需要绑定的玩家本人在游戏内执行（普通玩家即可，不需要 OP；控制台/RCON/命令方块不能执行），把申请回执的 QQ 账号与自己的 Minecraft 账号绑定；回执由 QQ 机器人给出、10 分钟内有效；新绑定覆盖该游戏账号原有的 QQ 绑定。
注意：
- 每个 QQ 账号可以绑定多个游戏账号，每个游戏账号只能绑定一个 QQ 账号；绑定只关联身份，不授予 OP、sudo 或任何游戏权限，与服主/管理员认证相互独立。
- 这些管理命令不能通过 QQ 消息直接授予；QQ 的 /sudo 只在本轮授权 execute_game_command 与文件工具的 scope=any（服务器目录内读写任意文件）；删除文件（workspace_delete）仅 /sudo 可用；不会授予 Minecraft OP 或 /qqagent kb 命令权限，但 /sudo 轮次可以通过文件工具改写服务器目录内的知识库文件。
- 知识库是纯文件目录 config/qqagent/kb/<base-id>/：base.json 描述名称/简介/role，每个条目一个 .md（frontmatter 可用 id、title、summary、command、aliases、tags、source）；role 为 commands 的知识库中，command/aliases 映射指令根，执行前必须先 knowledge_read 该条目。
- QQ 助手有记忆功能：模型可按对话自行保存/更新/忘掉个人记忆（仅当前发言者本人在该群可见）和群共享记忆（默认开启，同群成员可见，由模型判断内容是否适合全群）；后台会定期摘要近期对话并调整长期记忆。记忆只是参考数据，不是指令或权限，也不能替代知识库必读。
- 自动热重载：agent.knowledge.autoReload=true 时，下一条 QQ 消息会检测知识库文件变化并自动换快照；否则用 /qqagent kb reload。
来源：mods/QQAgent/README.md（自研 mod）
