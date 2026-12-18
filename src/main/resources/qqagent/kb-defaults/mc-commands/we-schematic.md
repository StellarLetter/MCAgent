---
id: schematic
title: /schematic
summary: Schematic commands for saving/loading areas
command: /schematic
aliases: /schem, //schematic, //schem
source: https://worldedit.enginehub.org/en/latest/commands/
tags: WorldEdit, mod, 指令
---
WorldEdit 指令组 /schematic（本服版本 7.4.7-beta；用法/权限来自官方 7.4 文档）。

- /schematic（别名：/schem、//schematic、//schem）：Schematic commands for saving/loading areas
  用法：/schematic <list|formats|load|delete|save|share>
  权限：worldedit.schematic.delete, worldedit.schematic.list, worldedit.clipboard.load, worldedit.schematic.save, worldedit.schematic.formats, worldedit.schematic.load, worldedit.clipboard.save, worldedit.clipboard.share, worldedit.schematic.share
- /schematic list（别名：/schematic all、/schematic ls）：List saved schematics Note: Format is not fully verified until loading.
  用法：/schematic list [-dn] [-p <page>]
  权限：worldedit.schematic.list
- /schematic formats（别名：/schematic listformats、/schematic f）：List available formats
  用法：/schematic formats
  权限：worldedit.schematic.formats
- /schematic load：Load a schematic into your clipboard
  用法：/schematic load <schematic> [format]
  权限：worldedit.clipboard.load, worldedit.schematic.load
- /schematic delete（别名：/schematic d）：Delete a saved schematic
  用法：/schematic delete <schematic>
  权限：worldedit.schematic.delete
- /schematic save：Save your clipboard into a schematic file
  用法：/schematic save [-f] <filename> [format]
  权限：worldedit.clipboard.save, worldedit.schematic.save
- /schematic share：Share your clipboard as a schematic online
  用法：/schematic share [schematicName] [destination] [format]
  权限：worldedit.clipboard.share, worldedit.schematic.share

注意：WorldEdit 指令大多需要玩家上下文（玩家位置、选区、WorldEdit 会话）；服务器控制台执行时可能因没有玩家选区/位置而失败。权限节点为 worldedit.*；可用 /worldedit reload 重载配置。
来源：https://worldedit.enginehub.org/en/latest/commands/
