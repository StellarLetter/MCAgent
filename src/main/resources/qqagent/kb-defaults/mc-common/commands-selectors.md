---
id: commands-selectors
title: 指令基础：目标选择器、坐标与权限
summary: @p/@r/@a/@e/@s、选择器参数、绝对/相对/局部坐标、OP 权限等级
source: https://minecraft.wiki/w/Target_selectors
tags: 常识, 指令, 选择器, 坐标
---
- 目标选择器：@s（执行者自己）、@p（最近的玩家）、@r（随机玩家）、@a（所有玩家）、@e（所有实体）。@e 与 @a 默认不限制距离/顺序；@p/@r 有玩家/实体来源。选择器后可加参数，如 @a[distance=..10]、@e[type=minecraft:zombie,limit=1]、@p[x=0,y=64,z=0,r=50]、@e[tag=foo]、@s[gamemode=survival]；多个参数用逗号，取 AND。
- 常见参数：type、name、tag、team、distance、x/y/z、dx/dy/dz、r/rm、sort（nearest/furthest/random/arbitrary）、limit、gamemode、level、scores、nbt、predicate、advancements 等；参数语法因版本/命令而异，以 /help 和 Wiki 为准。
- 坐标：绝对坐标 x y z；相对坐标 ~ ~ ~（相对执行位置）；局部坐标 ^ ^ ^（相对执行者朝向，左/上/前）。可用 ~1.5 或 ^2；角度用浮点数；坐标可带小数。
- 相对坐标 ~0 0 ~ 表示当前高度；局部坐标 ^ ^ ^1 表示视线前方 1 格。使用 ~ 时若某轴上只写 ~ 表示与执行位置相同。
- 权限：OP 等级 0（所有人）、1（略高）、2（GAMEMASTER，大多数指令）、3（ADMIN，踢人/封禁/OP 等）、4（OWNER，停止/保存/性能等）。服务器控制台按最高权限执行；游戏内玩家需要对应 OP 等级。
- 命令中的字符串/JSON/SNBT 参数常需引号或转义（如 tellraw 的 JSON 文本）；不要把用户原话直接拼成指令。命令在服务端执行结果可能受区块未加载/权限/选择器无目标影响。
来源：https://minecraft.wiki/w/Target_selectors
