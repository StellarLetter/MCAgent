---
id: loot
title: /loot
summary: Drops items from a loot table into an inventory or the world.
command: loot
source: https://minecraft.wiki/w/Commands/loot
tags: 原版, 指令
---
用途：Drops the given loot table into the specified inventory or into the world.
权限等级：2（Java Edition，来源 Minecraft Wiki）
Java 语法：
- loot (give <players>|insert <targetPos>|spawn <targetPos>) <source>
- loot replace (block <targetPos>|entity <entities>) <slot> [<count>] <source>
- 其中 <source> 为：fish <loot_table> <pos> [<tool>|mainhand|offhand] | loot <loot_table> | kill <target> | mine <pos> [<tool>|mainhand|offhand]
来源：https://minecraft.wiki/w/Commands/loot
执行前请确认目标选择器、坐标与权限；本服务端通过控制台执行，实际可用性以服务端命令树为准。
