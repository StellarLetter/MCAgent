---
id: bluemap
title: /bluemap
summary: BlueMap 网页地图渲染管理命令
command: bluemap
source: https://bluemap.bluecolored.de/wiki/getting-started/Commands.html
tags: mod, BlueMap, 地图, 管理, 指令
---
用途：BlueMap 网页地图命令（本服安装的是带智能限流的 BlueMap SmartLimit fork，命令与官方一致）。通常不需要手动执行，BlueMap 会自动检测并渲染世界变化。
Java 语法：
- /bluemap — 显示 BlueMap 渲染状态（权限 bluemap.status）。
- /bluemap version — 显示版本与系统信息（bluemap.version）。
- /bluemap help — 显示 Wiki/支持链接（bluemap.help）。
- /bluemap reload [light] — 重载所有资源、配置和 Web 服务器；light 只重载配置不重载资源（bluemap.reload / bluemap.reload.light）。
- /bluemap maps — 列出已加载地图；/bluemap storages [<storage>] — 存储信息。
- /bluemap stop / start — 暂停/恢复所有渲染（跨重启保持）；/bluemap freeze <map-id> / unfreeze <map-id> — 暂停/恢复指定地图更新。
- /bluemap purge <map-id> — 清除该地图的所有渲染数据（之后会重新渲染；bluemap.purge，危险）。
- /bluemap update [map-id] [x z] [block-radius] — 更新全图或指定半径内变化的区块（bluemap.update）。
- /bluemap tasks — 查看渲染任务队列；/bluemap tasks cancel all|<task-ref> — 取消任务（bluemap.tasks / bluemap.tasks.cancel）。
- /bluemap troubleshoot [map] [x z] / /bluemap debug ... — 诊断信息。
注意：普通玩家没有这些权限；/bluemap purge、stop、freeze 等会影响网页地图显示，除非明确要求，不要通过 QQ 执行。本服网页地图地址见 server 知识库。BlueMap SmartLimit 只改变带宽限速，不改变上述命令。
来源：https://bluemap.bluecolored.de/wiki/getting-started/Commands.html
