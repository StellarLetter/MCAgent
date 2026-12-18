---
id: tool
title: /tool
summary: Binds a tool to the item in your hand
command: /tool
source: https://worldedit.enginehub.org/en/latest/commands/
tags: WorldEdit, mod, 指令
---
WorldEdit 指令组 /tool（本服版本 7.4.7-beta；用法/权限来自官方 7.4 文档）。

- /tool：Binds a tool to the item in your hand
  用法：/tool <cycler|repl|farwand|floodfill|deltree|stacker|selwand|tree|none|info|lrbuild|navwand>
- /tool cycler：Block data cycler tool
  用法：/tool cycler
  权限：worldedit.tool.data-cycler
- /tool repl：Block replacer tool
  用法：/tool repl <pattern>
  权限：worldedit.tool.replacer
- /tool farwand：Wand at a distance tool
  用法：/tool farwand
  权限：worldedit.tool.farwand
- /tool floodfill（别名：/tool flood）：Flood fill tool
  用法：/tool floodfill <pattern> <range>
  权限：worldedit.tool.flood-fill
- /tool deltree：Floating tree remover tool
  用法：/tool deltree
  权限：worldedit.tool.deltree
- /tool stacker：Block stacker tool
  用法：/tool stacker [range] [mask]
  权限：worldedit.tool.stack
- /tool selwand：Selection wand tool
  用法：/tool selwand
  权限：worldedit.setwand
- /tool tree：Tree generator tool
  用法：/tool tree [type]
  权限：worldedit.tool.tree
- /tool none（别名：/tool unbind）：Unbind a bound tool from your current item
  用法：/tool none
- /tool info：Block information tool
  用法：/tool info
  权限：worldedit.tool.info
- /tool lrbuild：Long-range building tool
  用法：/tool lrbuild <primary> <secondary>
  权限：worldedit.tool.lrbuild
- /tool navwand：Navigation wand tool
  用法：/tool navwand
  权限：worldedit.setwand

注意：WorldEdit 指令大多需要玩家上下文（玩家位置、选区、WorldEdit 会话）；服务器控制台执行时可能因没有玩家选区/位置而失败。权限节点为 worldedit.*；可用 /worldedit reload 重载配置。
来源：https://worldedit.enginehub.org/en/latest/commands/
