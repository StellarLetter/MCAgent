---
id: invite-as
title: /invite-as
summary: SMPAuth 控制台/RCON 代玩家创建子邀请码
command: invite-as
source: mods/SMPAuth/README.md（自研 mod，SMPAuth 1.4.0）
tags: 自研, SMPAuth, 邀请码, 管理, 指令
---
用途：仅服务器控制台/RCON 可用的 SMPAuth 管理命令；等效于目标玩家自己执行 /invite create，供管理员代玩家创建子邀请码。
Java 语法：
- /invite-as <玩家名|UUID> [<深度> <数量>]
注意：按目标玩家的邀请码额度创建子码，创建者/父码记为目标玩家，同样沿祖先链各扣 1 个名额；深度/数量规则同 /invite create（子深度 ≤ 目标码深度−1，子数量 ≤ 目标码数量上限；不带参数按 0 0 创建；只给一个参数是语法错误）。目标在线时必须已完成认证，离线时必须是有认证凭据（完成过认证）的档案；同名多档案需用 UUID。游戏内 OP 与命令方块都会被拒绝。
来源：mods/SMPAuth/README.md（自研 mod，SMPAuth 1.4.0）
