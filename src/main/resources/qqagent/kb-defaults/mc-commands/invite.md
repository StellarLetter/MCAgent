---
id: invite
title: /invite
summary: SMPAuth 邀请码：兑换、查看额度、创建/列出/撤销子邀请码
command: invite
source: mods/SMPAuth/README.md（自研 mod）
tags: 自研, SMPAuth, 认证, 指令
---
用途：SMPAuth 邀请码命令。未认证玩家只能使用 invite、login、set 三类命令；/invite 在登录世界也可用。
Java 语法：
- /invite <邀请码> — 未认证玩家兑换邀请码（可带或不带连字符，大小写不敏感；被兑换后永久绑定该 UUID）。
- /invite — 查看自己绑定的邀请码和剩余邀请额度。
- /invite create <深度> <数量> — 已认证且绑定了邀请码的玩家创建子码；深度 ≤ 自己的码深度−1，数量 ≤ 自己的码数量上限。
- /invite list — 列出自己创建的邀请码（含状态和剩余额度）。
- /invite revoke <邀请码> — 撤销自己创建且尚未被兑换的子码，归还父码名额。
注意：邀请码为 12 位（去掉 I/O/0/1），展示为 XXXX-XXXX-XXXX；创建者、父码、兑换者和额度会落盘。未认证玩家在登录世界完成邀请码认证后才会回到原位置。
来源：mods/SMPAuth/README.md（自研 mod）
