---
id: client-mods
title: 客户端需要安装哪些 mod
summary: 进服必需/可选/无需安装的客户端 mod 清单
source: 本服官网/运维文档（2026-12-18 整理，服主已逐条审批）
tags: 本服, 客户端, mod
---
- 必需：没有必须安装的 mod。Minecraft Java Edition 26.4 原版客户端即可进服；若用 Fabric，Fabric Loader/API 需与 26.4 匹配。SMPAuth 的邀请码/密码流程可用原版图形对话框完成，不需要客户端 mod。
- 语音聊天（唯一“不装就没有”的功能）：客户端需安装同版本 Simple Voice Chat（2.6.28+26.4）；不装仍可正常游戏和文字聊天，只不能语音。语音分组命令 /voicechat 也需要客户端。
- 可选（不装也能玩，只是体验不同）：
  - SMPAuth 客户端：缓存客户端密钥后自动挑战-应答登录；不装则每次用对话框/命令输入密码。MUA/正版外部认证不需要 SMPAuth 客户端：MUA 用启动器 authlib-injector 外置登录，正版用官方账号即可；ZstdNet 客户端也是可选的，只影响压缩（不装 ZstdNet 客户端时连接加密）。
  - roadtoloop（SpecialEnchant）客户端：猩红 HUD、物品栏里的扩展背包格、特殊书模型、自定义药水图标与提示、特殊书架红色粒子；伪翼（滑翔药水）必须装客户端才能开始滑翔。
  - ZstdNet 客户端：与服务器压缩代理配合节省流量；不装走 raw 直通。
- 不需要安装：服务端管理/功能 mod 的客户端部分不必安装——LuckPerms、WorldEdit、Worlds（mc-worlds）、BlueMap、TinyMOTD、WebHost、MultiManhunt、WorldsI18n 都以服务端运行；MultiManhunt 纯服务端、客户端无需安装；Worlds 客户端可选（只为游戏规则提示等界面增强）。
- 所有客户端 mod 版本必须与服务器 26.4 对应；整合包/更新以群公告和官网为准。
