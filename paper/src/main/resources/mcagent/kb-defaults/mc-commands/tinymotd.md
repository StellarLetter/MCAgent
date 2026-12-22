---
id: tinymotd
title: /tinymotd
summary: TinyMOTD 管理命令：查看状态、重载配置、预览 MOTD
command: tinymotd
source: mods/TinyMOTD/README.md（自研 mod）
tags: 自研, TinyMOTD, 管理, 指令
---
用途：TinyMOTD（纯服务端 MOTD 定制）管理命令；需要 OP（权限等级 2 / GAMEMASTERS）。
Java 语法：
- /tinymotd status — 查看状态。
- /tinymotd reload — 重载配置（解析失败时会保留旧配置并提示）。
- /tinymotd preview — 按当前配置随机选取并预览 MOTD（让执行者看到效果）。
注意：TinyMOTD 支持多套随机 MOTD、图标轮换、& 与 &#RRGGBB 样式和 {online} 等占位符；修改配置后需 reload 生效。控制台/OP 可执行；普通玩家不可用。
来源：mods/TinyMOTD/README.md（自研 mod）
