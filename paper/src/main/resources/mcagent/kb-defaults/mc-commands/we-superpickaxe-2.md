---
id: superpickaxe
title: /superpickaxe
summary: Super-pickaxe commands
command: /superpickaxe
aliases: /pickaxe, /sp
source: https://worldedit.enginehub.org/en/latest/commands/
tags: WorldEdit, mod, 指令
---
WorldEdit 指令组 /superpickaxe（本服版本 7.4.7-beta；用法/权限来自官方 7.4 文档）。

- /superpickaxe（别名：/pickaxe、/sp）：Super-pickaxe commands
  用法：/superpickaxe <single|area|recursive>
  权限：worldedit.superpickaxe.area, worldedit.superpickaxe.recursive, worldedit.superpickaxe
- /superpickaxe single：Enable the single block super pickaxe mode
  用法：/superpickaxe single
  权限：worldedit.superpickaxe
- /superpickaxe area：Enable the area super pickaxe pickaxe mode
  用法：/superpickaxe area <range>
  权限：worldedit.superpickaxe.area
- /superpickaxe recursive（别名：/superpickaxe recur）：Enable the recursive super pickaxe pickaxe mode
  用法：/superpickaxe recursive <range>
  权限：worldedit.superpickaxe.recursive

注意：WorldEdit 指令大多需要玩家上下文（玩家位置、选区、WorldEdit 会话）；服务器控制台执行时可能因没有玩家选区/位置而失败。权限节点为 worldedit.*；可用 /worldedit reload 重载配置。
来源：https://worldedit.enginehub.org/en/latest/commands/
