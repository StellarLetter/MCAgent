---
id: voicechat
title: /voicechat
summary: Simple Voice Chat 语音聊天分组命令（仅游戏内、需客户端）
command: voicechat
source: https://modrepo.de/minecraft/voicechat/wiki/commands
tags: mod, VoiceChat, 语音, 玩家指令
---
用途：Simple Voice Chat 的语音分组命令。所有语音聊天命令只能在游戏内执行，控制台无法执行；执行者必须装有 Simple Voice Chat 客户端。
Java 语法：
- /voicechat help — 显示所有可用命令。
- /voicechat test <PLAYERNAME> — 测试指定玩家的语音连接（需要 voicechat.admin 权限）。
- /voicechat invite <PLAYERNAME> — 邀请玩家加入你所在的组。
- /voicechat join <GROUP-NAME> — 按组名加入（只有恰好一个同名组时可用）。
- /voicechat join <GROUP-ID> — 按组 ID 加入（通常由接受邀请自动执行，不建议手输）。
- /voicechat leave — 离开当前语音组。
注意：服务器启用了语音聊天（UDP 端口在外网配置，客户端通过服务端下发的配置连接）；没装客户端 mod 无法语音，也不能使用这些命令。服务器配置中语音分组功能可以被禁用，此时相关命令不可用。分组是语音层面，不改变游戏位置或队伍。
来源：https://modrepo.de/minecraft/voicechat/wiki/commands
