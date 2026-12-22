---
id: execute
title: /execute
summary: Executes another command.
command: execute
source: https://minecraft.wiki/w/Commands/execute
tags: 原版, 指令
---
用途：Executes another command.
权限等级：2（Java Edition，来源 Minecraft Wiki）
Java 语法：
- execute <子命令>... [run <命令>]
- 修饰：as <目标> | at <目标> | positioned <坐标|as <目标>|over <高度图>> | rotated <角度|as <目标>> | facing <坐标|entity <目标> <anchor>> | in <维度> | anchored <eyes|feet> | align <axes> | on <relation> | summon <entity>
- 条件：if / unless  block|blocks|biome|entity|data|dimension|function|items|loaded|score ...
- 存储：store (result|success) (block|bossbar|entity|score|storage) ...
- run：执行内部命令（必须放在链尾）；内部命令同样必须先读对应指令条目。
- 示例：execute as @a at @s run say hello
来源：https://minecraft.wiki/w/Commands/execute
执行前请确认目标选择器、坐标与权限；本服务端通过控制台执行，实际可用性以服务端命令树为准。
