---
id: item
title: /item
summary: Manipulates items in inventories.
command: item
source: https://minecraft.wiki/w/Commands/item
tags: 原版, 指令
---
用途：Manipulates items in inventories.
权限等级：2（Java Edition，来源 Minecraft Wiki）
Java 语法：
- item modify (block <pos>|entity <targets>) <slot> <modifier>
- item replace (block <pos>|entity <targets>) <slot> with <item> [<count>]
- item replace (block <pos>|entity <targets>) <slot> from (block <sourcePos>|entity <sourceTarget>) <sourceSlot> [<modifier>]
- item override (block <pos>|entity <targets>) <slots> with <item> [<count>]
- item override (block <pos>|entity <targets>) <slots> from (block <sourcePos>|entity <sourceTarget>) <sourceSlots> [<modifier>]
- item fill (block <pos>|entity <targets>) <slots> with <item> [<count>]
- item fill (block <pos>|entity <targets>) <slots> from (block <sourcePos>|entity <sourceTarget>) <sourceSlots> [<modifier>]
- item ...
- item (modify (block <pos>|entity <targets>) <slot> <modifier>|replace (block <pos>|entity <targets>) <slot> (with <item> [<count>]|from (block <sourcePos>|entity <sourceTarget>) <sourceSlot> [<modifier>])|(override|fill) (block <pos>|entity <targets>) <slots> (with <item> [<count>]|from (block <sourcePos>|entity <sourceTarget>) <sourceSlots> [<modifier>]))
- item modify block <pos> <slot> <modifier>
- item modify entity <targets> <slot> <modifier>
- item replace block <pos> <slot> with <item> [<count>]
- item replace block <pos> <slot> from block <sourcePos> <sourceSlot> [<modifier>]
- item replace block <pos> <slot> from entity <sourceTarget> <sourceSlot> [<modifier>]
- item replace entity <targets> <slot> with <item> [<count>]
- item replace entity <targets> <slot> from block <sourcePos> <sourceSlot> [<modifier>]
- item replace entity <targets> <slot> from entity <sourceTarget> <sourceSlot> [<modifier>]
- item override block <pos> <slot> with <item> [<count>]
- item override block <pos> <slot> from block <sourcePos> <sourceSlots> [<modifier>]
- item override block <pos> <slot> from entity <sourceTarget> <sourceSlots> [<modifier>]
- item override entity <targets> <slot> with <item> [<count>]
- item override entity <targets> <slot> from block <sourcePos> <sourceSlots> [<modifier>]
- item override entity <targets> <slot> from entity <sourceTarget> <sourceSlots> [<modifier>]
- item fill block <pos> <slots> with <item> [<count>]
- item fill block <pos> <slots> from block <sourcePos> <sourceSlots> [<modifier>]
- item fill block <pos> <slots> from entity <sourceTarget> <sourceSlots> [<modifier>]
- item fill entity <targets> <slots> with <item> [<count>]
- item fill entity <targets> <slots> from block <sourcePos> <sourceSlots> [<modifier>]
- item fill entity <targets> <slots> from entity <sourceTarget> <sourceSlots> [<modifier>]
来源：https://minecraft.wiki/w/Commands/item
执行前请确认目标选择器、坐标与权限；本服务端通过控制台执行，实际可用性以服务端命令树为准。
