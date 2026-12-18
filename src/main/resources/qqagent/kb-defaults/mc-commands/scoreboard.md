---
id: scoreboard
title: /scoreboard
summary: Manages scoreboard objectives and players.
command: scoreboard
source: https://minecraft.wiki/w/Commands/scoreboard
tags: 原版, 指令
---
用途：Manages scoreboard objectives and players.
权限等级：2（Java Edition，来源 Minecraft Wiki）
Java 语法（目标/显示）：
- scoreboard objectives list
- scoreboard objectives add <objective> <criteria> [<displayName>]
- scoreboard objectives remove <objective>
- scoreboard objectives setdisplay <slot> [<objective>]
- scoreboard objectives modify <objective> displayautoupdate <value>
- scoreboard objectives modify <objective> displayname <displayName>
- scoreboard objectives modify <objective> numberformat [blank|fixed <component>|styled <style>]
- scoreboard objectives modify <objective> rendertype (hearts|integer)
玩家分数子命令（scoreboard players ...）：
- scoreboard players list [<target>]
- scoreboard players get <target> <objective>
- scoreboard players set <targets> <objective> <score>
- scoreboard players add <targets> <objective> <count>
- scoreboard players remove <targets> <objective> <count>
- scoreboard players reset <targets> [<objective>]
- scoreboard players enable <targets> <objective>
- scoreboard players display name <targets> <objective> <displayName>
- scoreboard players display numberformat <targets> <objective> <numberformat>
- scoreboard players operation <targets> <targetObjective> <operation> <source> <sourceObjective>
来源：https://minecraft.wiki/w/Commands/scoreboard
执行前请确认目标选择器、坐标与权限；本服务端通过控制台执行，实际可用性以服务端命令树为准。
