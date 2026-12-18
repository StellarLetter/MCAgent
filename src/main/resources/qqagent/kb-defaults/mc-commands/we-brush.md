---
id: brush
title: /brush
summary: Brushing commands
command: /brush
aliases: /br, //brush, //br
source: https://worldedit.enginehub.org/en/latest/commands/
tags: WorldEdit, mod, 指令
---
WorldEdit 指令组 /brush（本服版本 7.4.7-beta；用法/权限来自官方 7.4 文档）。

- /brush（别名：/br、//brush、//br）：Brushing commands
  用法：/brush <forest|splatter|butcher|paint|none|clipboard|snowsmooth|gravity|heightmap|extinguish|feature|sphere|raise|smooth|cylinder|set|apply|deform|lower|erode|dilate|snow|biome|morph>
- /brush forest：Forest brush, creates a forest in the area
  用法：/brush forest <shape> [radius] [density] <type>
  权限：worldedit.brush.forest
- /brush splatter（别名：/brush splat）：Choose the splatter brush
  用法：/brush splatter <pattern> [radius] [decay]
  权限：worldedit.brush.splatter
- /brush butcher（别名：/brush kill）：Butcher brush, kills mobs within a radius
  用法：/brush butcher [-abfgnprtw] [radius]
  权限：worldedit.brush.butcher
- /brush paint：Paint brush, apply a function to a surface
  用法：/brush paint <shape> [radius] [density] <forest|item|set>
  权限：worldedit.brush.paint
- /brush none（别名：/brush unbind）：Unbind a bound brush from your current item
  用法：/brush none
- /brush clipboard（别名：/brush copy）：Choose the clipboard brush
  用法：/brush clipboard [-abeov] [-m <sourceMask>]
  权限：worldedit.brush.clipboard
- /brush snowsmooth：Choose the snow terrain softener brush Example: '/brush snowsmooth 5 1 -l 3'
  用法：/brush snowsmooth [radius] [iterations] [-l <snowBlockCount>] [-m <mask>]
  权限：worldedit.brush.snowsmooth
- /brush gravity（别名：/brush grav）：Gravity brush, simulates the effect of gravity
  用法：/brush gravity [radius] [-h <height>]
  权限：worldedit.brush.gravity
- /brush heightmap：Heightmap brush, raises or lowers terrain using an image heightmap
  用法：/brush heightmap [-efr] <imageName> [radius] [intensity]
  权限：worldedit.brush.heightmap
- /brush extinguish（别名：/brush ex）：Shortcut fire extinguisher brush
  用法：/brush extinguish [radius]
  权限：worldedit.brush.ex
- /brush feature：Feature brush, paints Minecraft generation features
  用法：/brush feature <shape> [radius] [density] <type>
  权限：worldedit.brush.feature
- /brush sphere（别名：/brush s）：Choose the sphere brush
  用法：/brush sphere [-h] <pattern> [radius]
  权限：worldedit.brush.sphere
- /brush raise：Raise brush, raise all blocks by one
  用法：/brush raise <shape> [radius]
  权限：worldedit.brush.raise
- /brush smooth：Choose the terrain softener brush Example: '/brush smooth 2 4 grass_block,dirt,stone'
  用法：/brush smooth [radius] [iterations] [mask]
  权限：worldedit.brush.smooth
- /brush cylinder（别名：/brush cyl、/brush c）：Choose the cylinder brush
  用法：/brush cylinder [-h] <pattern> [radius] [height]
  权限：worldedit.brush.cylinder
- /brush set：Set brush, sets all blocks in the area
  用法：/brush set <shape> [radius] <pattern>
  权限：worldedit.brush.set
- /brush apply：Apply brush, apply a function to every block
  用法：/brush apply <shape> [radius] <forest|item|set>
  权限：worldedit.brush.apply
- /brush deform：Deform brush, applies an expression to an area
  用法：/brush deform [-or] <shape> [radius] [expression]
  权限：worldedit.brush.deform
- /brush lower：Lower brush, lower all blocks by one
  用法：/brush lower <shape> [radius]
  权限：worldedit.brush.lower
- /brush erode：Erode preset for morph brush, erodes blocks in the area
  用法：/brush erode [brushSize]
  权限：worldedit.brush.morph
- /brush dilate：Dilate preset for morph brush, dilates blocks in the area
  用法：/brush dilate [brushSize]
  权限：worldedit.brush.morph
- /brush snow：Snow brush, sets snow in the area
  用法：/brush snow [-s] <shape> [radius]
  权限：worldedit.brush.snow
- /brush biome：Biome brush, sets biomes in the area
  用法：/brush biome [-c] <shape> [radius] <biomeType>
  权限：worldedit.brush.biome
- /brush morph：Morph brush, morphs blocks in the area
  用法：/brush morph [brushSize] [minErodeFaces] [numErodeIterations] [minDilateFaces] [numDilateIterations]
  权限：worldedit.brush.morph

注意：WorldEdit 指令大多需要玩家上下文（玩家位置、选区、WorldEdit 会话）；服务器控制台执行时可能因没有玩家选区/位置而失败。权限节点为 worldedit.*；可用 /worldedit reload 重载配置。
来源：https://worldedit.enginehub.org/en/latest/commands/
