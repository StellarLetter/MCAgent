---
id: skull
title: /skull
summary: SkinsRestorer 获取带指定皮肤的玩家头颅
command: skull
source: https://skinsrestorer.net/docs/reference/commands-permissions
tags: mod, SkinsRestorer, 皮肤, 玩家指令
---
用途：SkinsRestorer 的 /skull 命令：获取带指定皮肤的玩家头颅。权限节点 skinsrestorer.command.skull（内置权限组不包含，需显式授予）。
Java 语法（子命令以 /skull help 为准）：
- /skull get <player> — 获取指定玩家的头颅；控制台必须用子命令形式。
- /skull get <player> <selector> — 把头颅发给指定目标（游戏内/有玩家上下文）。
- /skull get url <url> — 用皮肤图片链接生成头颅。
- /skull random — 随机皮肤头颅。
- 游戏内短形式 /skull <skinName> [<selector>] 只在游戏内可用。
注意：头颅请求默认 30 秒冷却；皮肤名/输入含空格要加引号；控制台请用 /skull get，不要用游戏内短形式。具体子命令/参数以官方命令文档与 /skull help 为准。
来源：https://skinsrestorer.net/docs/reference/commands-permissions
