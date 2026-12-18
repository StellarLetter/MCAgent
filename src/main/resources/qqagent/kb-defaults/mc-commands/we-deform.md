---
id: //deform
title: //deform
summary: Deforms a selected region with an expression The expression is executed for each block and is expected to modify the variables x, y and z to point to a new bloc
command: //deform
source: https://worldedit.enginehub.org/en/latest/commands/
tags: WorldEdit, mod, 指令
---
WorldEdit 指令组 //deform（本服版本 7.4.7-beta；用法/权限来自官方 7.4 文档）。

- //deform：Deforms a selected region with an expression The expression is executed for each block and is expected to modify the variables x, y and z to point to a new block to fetch. For details, see https://ehub.to/we/expr
  用法：//deform [-clor] <expression...>
  权限：worldedit.region.deform

注意：WorldEdit 指令大多需要玩家上下文（玩家位置、选区、WorldEdit 会话）；服务器控制台执行时可能因没有玩家选区/位置而失败。权限节点为 worldedit.*；可用 /worldedit reload 重载配置。
来源：https://worldedit.enginehub.org/en/latest/commands/
