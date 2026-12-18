---
id: mh
title: /mh
summary: MultiManhunt 管理命令（初始化、设置逃跑者、重置、重载）
command: mh
source: mods/MultiManhunt/README.md（自研 mod）
tags: 自研, MultiManhunt, 管理, 指令
---
用途：多世界「猎人游戏」(ManHunt) 池的管理命令；需要 OP（等级 2）。
Java 语法：
- /mh（无参数）— 打印状态概览（池成员、逃跑者、世界状态）。
- /mh init — 初始化一局：确保世界组 manhunt:game 和三个专用世界存在（不存在则新建，存在则复用），关闭定位条，重置并传送所有池内玩家；不清空池成员。
- /mh runner <玩家...> — 设置逃跑者（必须是池内在线玩家）；原有逃跑者会被整体清除，其余池内玩家都是猎人并补发追踪指南针。
- /mh reset — 只重置池内玩家的物品、经验、成就、状态，不碰世界。
- /mh reload — 重新加载 config/multimanhunt.yml。
注意：对局在独立世界组 manhunt:game 中，池外玩家完全不受影响；跨组切换相当于重新登录，玩家数据按组隔离。换地形需要先 /worlds delete manhunt:world 等卸载后再 /mh init。管理员不能用 /mh 命令把未加入池的玩家拉进对局（先用 /join）。
来源：mods/MultiManhunt/README.md（自研 mod）
