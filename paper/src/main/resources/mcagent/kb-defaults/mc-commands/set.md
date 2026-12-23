---
id: set
title: /set
summary: SMPAuth 设置/修改登录密码
command: set
source: plugins/SMPAuth/README.md（Paper 插件 2.2.1）
tags: 自研, SMPAuth, 认证, 指令
---
用途：SMPAuth 设置或修改密码：已认证玩家可改密码；还没有客户端密钥、正在“设置密码”阶段的玩家用它完成认证。
Java 语法：
- /set <密码>
注意：密码为 6~64 位可见 ASCII，不能含空格、引号或反斜杠。未认证玩家只能执行 invite/login/set。不要把密码发给机器人或其他人。
来源：plugins/SMPAuth/README.md（Paper 插件 2.2.1）
