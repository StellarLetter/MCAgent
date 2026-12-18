---
id: clone
title: /clone
summary: Copies blocks from one place to another.
command: clone
source: https://minecraft.wiki/w/Commands/clone
tags: 原版, 指令
---
用途：Copies blocks from one place to another.
权限等级：2（Java Edition，来源 Minecraft Wiki）
Java 语法：
- clone <begin> <end> <destination> [replace [force|move|normal]]
- clone <begin> <end> <destination> masked [force|move|normal]
- clone <begin> <end> <destination> filtered <filter> [force|move|normal]
- clone from <sourceDimension> <begin> <end> <destination> [replace|masked|filtered <filter>] [force|move|normal]
- clone <begin> <end> to <targetDimension> <destination> [replace|masked|filtered <filter>] [force|move|normal]
- 可同时加 from <sourceDimension> 与 to <targetDimension>；force 强制重叠/越界，move 移动源区域，normal 默认。
来源：https://minecraft.wiki/w/Commands/clone
执行前请确认目标选择器、坐标与权限；本服务端通过控制台执行，实际可用性以服务端命令树为准。
