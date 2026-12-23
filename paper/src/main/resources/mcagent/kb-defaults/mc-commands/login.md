---
id: login
title: /login
summary: SMPAuth 密码登录（未认证玩家）
command: login
source: plugins/SMPAuth/README.md（Paper 插件 2.2.1）
tags: 自研, SMPAuth, 认证, 指令
---
用途：SMPAuth 未认证玩家用密码登录（未装 SMPAuth 客户端时的兜底方式；装了客户端且缓存了密钥时通常自动认证）。已通过 MUA/正版外部认证的玩家通常不需要密码；原来的密码仍可作为备用方式登录。
Java 语法：
- /login <密码>
注意：密码为 6~64 位可见 ASCII，不能含空格、引号或反斜杠；连续 5 次失败会锁定 60 秒，两次尝试至少间隔 0.5 秒。未认证玩家只能执行 invite/login/set，其他命令（包括 /auth）会被拦截并提示“请先完成认证”。原版对话框的密码输入框明文显示。
来源：plugins/SMPAuth/README.md（Paper 插件 2.2.1）
