---
id: sr
title: /sr
summary: SkinsRestorer 管理与维护命令（/skinsrestorer 是其别名）
command: sr
aliases: /skinsrestorer
source: https://skinsrestorer.net/docs/reference/commands-permissions
tags: mod, SkinsRestorer, 管理, 指令
---
用途：SkinsRestorer 管理与维护命令集；/skinsrestorer 是 /sr 的别名。多数需要 skinsrestorer.admin 等管理员权限。
Java 语法（常用，最终以 /sr help 为准）：
- /sr help [query] — 查看命令帮助。
- /sr reload — 重载配置（管理员）。
- /sr status — 检查账号/皮肤服务状态。
- /sr info <player|skin> — 查看玩家或皮肤信息。
- /sr applyskin <selector> — 重新应用目标已保存的皮肤。
- /sr createcustom — 创建自定义皮肤；/sr setcustomname — 修改自定义皮肤显示名。
- /sr drop / /sr purgeolddata — 删除已存皮肤数据（purgeolddata 仅控制台；会删除数据，先备份）。
- /sr dump — 生成并上传诊断报告（可能含服务器信息，谨慎使用）。
- /sr purgeolddata — 仅控制台。
注意：/sr 的具体子命令、权限节点和可用性随 SkinsRestorer 版本/平台（代理模式）变化；控制台执行时省略前导斜杠。完整表格见官方命令文档。
来源：https://skinsrestorer.net/docs/reference/commands-permissions
