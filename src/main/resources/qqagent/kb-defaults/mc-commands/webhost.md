---
id: webhost
title: /webhost
summary: WebHost 管理命令：查看状态、重载配置、启动/停止内嵌 HTTP 服务
command: webhost
source: mods/WebHost/README.md（自研 mod）
tags: 自研, WebHost, 管理, 指令
---
用途：WebHost（在服务器内托管静态站点与 /api/status、/api/players 等 JSON API）管理命令；需要 OP（权限等级 2 / GAMEMASTERS）。
Java 语法：
- /webhost status — 查看 HTTP 服务是否运行、访问地址、站点根目录、配置路径、在线人数、TPS/MSPT。
- /webhost reload — 重新读取 config/webhost/config.properties 并重启 HTTP 服务（配置非法时保留旧配置并报错）。
- /webhost start — 启动内嵌 HTTP 服务。
- /webhost stop — 停止内嵌 HTTP 服务。
注意：静态页面文件每次请求实时读取，改页面不用 reload；改了配置才需要 /webhost reload。HTTPS 密钥库变化且 https-auto-reload=true 时 mod 会自动重载配置并重启监听。当前本地测试服中 WebHost jar 处于 .disable 状态，命令可能不可用，以实际加载为准。
来源：mods/WebHost/README.md（自研 mod）
