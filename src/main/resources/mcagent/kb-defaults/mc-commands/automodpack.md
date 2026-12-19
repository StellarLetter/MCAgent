---
id: automodpack
title: /automodpack
summary: AutoModpack 整合包发布/托管/配置命令（短形式 /amp）
command: automodpack
aliases: /amp
source: https://moddedmc.wiki/en/project/automodpack/latest/docs/commands
tags: mod, AutoModpack, 整合包, 管理, 指令
---
用途：AutoModpack 整合包自动分发 mod 的服务端命令。所有其余命令需要 OP 等级 3（与 /ban 相同）；`/automodpack` 不带参数时显示版本和命令列表，任何人可执行。短形式 /amp 等价。
Java 语法（常用）：
- /automodpack — 显示版本与命令摘要。
- /automodpack generate [notes <text>] — 发布整合包新版本；玩家下次启动/进服时获取。
- /automodpack generate preview [notes <text>] — 预览会改动哪些文件，不发布。
- /automodpack generate if-content <guard-token> [notes <text>] — 仅当内容仍匹配预览返回的 guard token 时发布。
- /automodpack generate history / revert <number> [confirm] / replace-notes / storage — 版本历史、回滚、补丁说明、存储管理。
- /automodpack groups [<id>] / groups import [<folder>] — 查看/导出自定义组。
- /automodpack host — 查看内置整合包下载主机状态；host start / stop / restart 启停/重启；host activity / fingerprint [dns <hostname>]。
- /automodpack config reload — 重新读取 server.toml；改网络设置后需要 host restart。
注意：发布/回滚会影响所有玩家的整合包，务必确认；多数命令在后台执行，结果可能稍后显示。当前本地测试服的 AutoModpack 是 .disable 状态，命令可能不可用；正式服以实际加载为准。
来源：https://moddedmc.wiki/en/project/automodpack/latest/docs/commands
