---
id: auth
title: /auth
summary: SMPAuth 管理员命令：放行玩家、创建根邀请码、查看档案/邀请码、提升额度
command: auth
source: mods/SMPAuth/README.md（自研 mod）
tags: 自研, SMPAuth, 认证, 管理, 指令
---
用途：SMPAuth 管理员命令。首次引导只能在服务器控制台/RCON 完成；未认证玩家（包括 OP）不能使用任何 /auth 命令。
Java 语法：
- /auth — 已认证玩家执行时仅提示已认证，无实际放行作用。
- /auth <玩家> — 已认证 OP、服务器控制台或 RCON 放行指定在线玩家；装了 SMPAuth 客户端会下发/轮换客户端密钥并等待回执，没有客户端则要求设置密码（已有密码则直接放行）。
- /auth root <最大深度> <最大数量> — 创建根邀请码（可创建多张；控制台/RCON 或已认证 OP）。
- /auth info <玩家名|UUID> — 查看玩家认证档案（凭据有无、正版标记、绑定邀请码/额度、放行人/时间等；不输出密钥或哈希）。
- /auth code <邀请码> — 查看邀请码类型、深度/数量/剩余名额、状态、创建者、父码、持有者。
- /auth quota <玩家名|UUID> <最大深度> <最大数量> — 调整玩家邀请额度，只升不降、不能相同；玩家没有邀请码时会创建并绑定一张个人根码；深度 0~32、数量 0~1000。
注意：/auth 需要 OP 权限（MANAGE）且调用者必须已认证或为控制台/RCON；未认证玩家即使有 OP 也不能自己放行自己。玩家名重名时改用 UUID。
来源：mods/SMPAuth/README.md（自研 mod）
