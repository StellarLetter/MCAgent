---
id: worldedit
title: /worldedit
summary: WorldEdit commands
command: /worldedit
aliases: /we
source: https://worldedit.enginehub.org/en/latest/commands/
tags: WorldEdit, mod, 指令
---
WorldEdit 指令组 /worldedit（本服版本 7.4.7-beta；用法/权限来自官方 7.4 文档）。

- /worldedit（别名：/we）：WorldEdit commands
  用法：/worldedit <help|version|trace|reload|cui|tz|report>
- /worldedit help：Displays help for WorldEdit commands
  用法：/worldedit help [-s] [-p <page>] [command...]
  权限：worldedit.help
- /worldedit version（别名：/worldedit ver）：Get WorldEdit version
  用法：/worldedit version
- /worldedit trace：Toggles trace hook
  用法：/worldedit trace [hookMode]
- /worldedit reload：Reload configuration
  用法：/worldedit reload
  权限：worldedit.reload
- /worldedit cui：Complete CUI handshake (internal usage)
  用法：/worldedit cui
- /worldedit tz：Set your timezone for snapshots
  用法：/worldedit tz <timezone>
- /worldedit report：Writes a report on WorldEdit
  用法：/worldedit report [-p]
  权限：worldedit.report

注意：WorldEdit 指令大多需要玩家上下文（玩家位置、选区、WorldEdit 会话）；服务器控制台执行时可能因没有玩家选区/位置而失败。权限节点为 worldedit.*；可用 /worldedit reload 重载配置。
来源：https://worldedit.enginehub.org/en/latest/commands/
