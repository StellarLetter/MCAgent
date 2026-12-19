---
id: snapshot
title: /snapshot
summary: Snapshot commands for restoring backups
command: /snapshot
aliases: /snap
source: https://worldedit.enginehub.org/en/latest/commands/
tags: WorldEdit, mod, 指令
---
WorldEdit 指令组 /snapshot（本服版本 7.4.7-beta；用法/权限来自官方 7.4 文档）。

- /snapshot（别名：/snap）：Snapshot commands for restoring backups
  用法：/snapshot <before|use|sel|after|list>
  权限：worldedit.snapshots.restore, worldedit.snapshots.list
- /snapshot before：Choose the nearest snapshot before a date
  用法：/snapshot before <date>
  权限：worldedit.snapshots.restore
- /snapshot use：Choose a snapshot to use
  用法：/snapshot use <name>
  权限：worldedit.snapshots.restore
- /snapshot sel：Choose the snapshot based on the list id
  用法：/snapshot sel <index>
  权限：worldedit.snapshots.restore
- /snapshot after：Choose the nearest snapshot after a date
  用法：/snapshot after <date>
  权限：worldedit.snapshots.restore
- /snapshot list：List snapshots
  用法：/snapshot list [-p <page>]
  权限：worldedit.snapshots.list

注意：WorldEdit 指令大多需要玩家上下文（玩家位置、选区、WorldEdit 会话）；服务器控制台执行时可能因没有玩家选区/位置而失败。权限节点为 worldedit.*；可用 /worldedit reload 重载配置。
来源：https://worldedit.enginehub.org/en/latest/commands/
