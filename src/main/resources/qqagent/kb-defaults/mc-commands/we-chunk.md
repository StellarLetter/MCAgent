---
id: //chunk
title: //chunk
summary: Set the selection to your current chunk. This command selects 256-block-tall areas, which can be specified by the y-coordinate. E.g. -c x,1,z will select from y
command: //chunk
source: https://worldedit.enginehub.org/en/latest/commands/
tags: WorldEdit, mod, 指令
---
WorldEdit 指令组 //chunk（本服版本 7.4.7-beta；用法/权限来自官方 7.4 文档）。

- //chunk：Set the selection to your current chunk. This command selects 256-block-tall areas, which can be specified by the y-coordinate. E.g. -c x,1,z will select from y=256 to y=511.
  用法：//chunk [-cs] [coordinates]
  权限：worldedit.selection.chunk

注意：WorldEdit 指令大多需要玩家上下文（玩家位置、选区、WorldEdit 会话）；服务器控制台执行时可能因没有玩家选区/位置而失败。权限节点为 worldedit.*；可用 /worldedit reload 重载配置。
来源：https://worldedit.enginehub.org/en/latest/commands/
