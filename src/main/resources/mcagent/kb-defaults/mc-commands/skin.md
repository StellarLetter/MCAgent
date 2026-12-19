---
id: skin
title: /skin
summary: SkinsRestorer 玩家换肤命令（离线服也显示皮肤）
command: skin
source: https://skinsrestorer.net/docs/reference/commands-permissions
tags: mod, SkinsRestorer, 皮肤, 玩家指令
---
用途：SkinsRestorer 玩家换肤命令；无 <selector> 时只作用于执行者（只能游戏内用），控制台请用 /skin set 并指定 selector。
Java 语法：
- /skin <skinName> — 在游戏内给自己设置指定 Minecraft 账号的皮肤。
- /skin set <skinName> [<selector>] — 设置皮肤（控制台可用；selector 可为在线玩家名、UUID、-all、-random 或用 + 连接多个目标；需要 skinsrestorer.command.set 等权限）。
- /skin url <url> [<selector>]（也可用 /skin set url <url>）— 用 PNG 链接作为皮肤。
- /skin clear [<selector>] — 清除皮肤选择，回到账号/默认皮肤。
- /skin update [<selector>] — 更新皮肤数据。
- /skin random [<selector>] — 随机皮肤；/skin search <query> — 搜索皮肤；/skin edit — 在线编辑当前皮肤；/skin undo — 恢复上一个皮肤；/skin favourite — 收藏当前皮肤；/skin upload — 上传皮肤。
- /skin help [query] — 查看帮助。
注意：默认皮肤修改有 30 秒冷却（skinsrestorer.bypasscooldown 可绕过）；离线客户端可能显示警告（/skin notification ignore-cracked-client 关闭）；皮肤 URL/名称中的空格要加引号。玩家自服务权限在 skinsrestorer.player 中默认拥有。
来源：https://skinsrestorer.net/docs/reference/commands-permissions
