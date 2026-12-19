---
id: roadtoloop
title: /roadtoloop
summary: 朔望之路（SpecialEnchant）管理/功能命令：特殊书、猩红经验、自定义药水、重载
command: roadtoloop
source: mods/SpecialEnchant/README.md（自研 mod）
tags: 自研, SpecialEnchant, roadtoloop, 指令
---
用途：朔望之路（roadtoloop）特殊附魔与猩红经验 mod 的命令。
Java 语法：
- /roadtoloop book [player] — 给特殊书（OP）。
- /roadtoloop backpack — 打开扩展背包的箱子形状兜底界面（所有玩家；未装客户端 mod 的玩家用；装了客户端的玩家使用物品栏右侧的扩展槽）。
- /roadtoloop xp get [player] — 查看玩家猩红经验（OP）。
- /roadtoloop xp add <points> [player] — 增加猩红经验（OP）。
- /roadtoloop xp set <level> [player] — 设置猩红等级（OP）。
- /roadtoloop xp unlock [player] — 解锁猩红经验显示（OP）。
- /roadtoloop potion give <kind> [version] [form] [player] — 给药水（OP）。kind：reach、fake_wings、danger、peace、glow、mark、scales、saturation；version：base（默认）、long、strong；form：potion（默认）、splash、lingering。
- /roadtoloop potion status [player] — 查看自定义药水状态（OP）。
- /roadtoloop potion clear [player] — 清除自定义药水状态（OP）。
- /roadtoloop reload — 重新加载 config/roadtoloop.properties（OP）。
- 配置 debug=true 时另有 OP 专用 /roadtoloop debug ... 诊断命令（putbook、scan、openenchant、openshelf、setitem、click、state、dropcrimson、expset、expinfo 等）。
注意：特殊报价以显示的等级作为猩红等级门槛，每次使用消耗 slot+1 级猩红经验（1/2/3 级）；猩红经验是独立于原版经验的池子，死亡时全部掉落为猩红经验球，可被任何玩家吸收；未吸收过时不显示 HUD。特殊书目前没有生存获取途径，只能由管理员给。
来源：mods/SpecialEnchant/README.md（自研 mod）
