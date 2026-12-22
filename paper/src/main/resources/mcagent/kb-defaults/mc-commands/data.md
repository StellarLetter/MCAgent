---
id: data
title: /data
summary: Gets, merges, modifies, and removes block entity, entity, and command storage NBT data.
command: data
source: https://minecraft.wiki/w/Commands/data
tags: 原版, 指令
---
用途：Gets, merges, modifies, and removes block entity, entity, and command storage NBT data.
权限等级：2（Java Edition，来源 Minecraft Wiki）
Java 语法：
- data get (block <targetPos>|entity <target>|storage <target>) [<path>] [<scale>]
- data merge (block <targetPos>|entity <target>|storage <target>) <nbt>
- data modify (block <targetPos>|entity <target>|storage <target>) <targetPath> (append|prepend|merge|set) (value <value>|string ...|from ...|compute ...)
- data modify (block <targetPos>|entity <target>|storage <target>) <targetPath> insert <index> (value <value>|string ...|from ...|compute ...)
- data remove (block <targetPos>|entity <target>|storage <target>) <path>
来源：https://minecraft.wiki/w/Commands/data
执行前请确认目标选择器、坐标与权限；本服务端通过控制台执行，实际可用性以服务端命令树为准。
