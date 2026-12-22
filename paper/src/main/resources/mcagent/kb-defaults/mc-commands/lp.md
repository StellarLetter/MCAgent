---
id: lp
title: /lp
summary: LuckPerms 权限管理命令（别名 /luckperms 等）
command: lp
aliases: /luckperms, /perm, /perms, /permission, /permissions
source: https://luckperms.net/wiki/Command-Usage
tags: mod, LuckPerms, 权限, 管理, 指令
---
用途：LuckPerms 权限管理命令（Fabric 平台）；仅在控制台/有对应权限的管理员可用。直接输入 /lp 会列出你有权限使用的子命令。
Java 语法（常用）：
- /lp user <玩家> parent add <组> — 给玩家添加权限组（继承）。
- /lp user <玩家> parent set <组> — 设置玩家的唯一父组（清除其他父组）。
- /lp user <玩家> parent remove <组> — 移除玩家的父组。
- /lp user <玩家> permission set <节点> <true|false> [context...] — 设置玩家权限节点。
- /lp user <玩家> permission unset <节点> [context...] — 移除玩家权限节点。
- /lp user <玩家> permission check <节点> [context...] — 检查玩家是否拥有该节点。
- /lp user <玩家> meta set <key> <value> — 设置玩家 meta。
- /lp group <组> ... — 对组做同样操作（permission/parent/meta 等）。
- /lp info <玩家> — 查看玩家权限信息。
- /lp promote <玩家> [track] / /lp demote <玩家> [track] — 沿 track 升级/降级。
- /lp editor — 打开网页编辑器；/lp verbose on|off|record — 权限调试。
- /lp sync — 手动同步（如启用网络同步）。
注意：/lp 及其别名 /luckperms 在 Fabric 上等价；/perm、/perms、/permission、/permissions 是旧别名（Wiki 中标注 deprecated，仍可能可用）。命令参数与所需权限节点以 Wiki 当前页面为准；控制台执行不受游戏 OP 等级限制。
来源：https://luckperms.net/wiki/Command-Usage
