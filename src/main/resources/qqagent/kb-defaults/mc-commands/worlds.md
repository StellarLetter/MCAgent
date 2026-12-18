---
id: worlds
title: /worlds
summary: Worlds（mc-worlds）多世界与世界组管理（OP 2）
command: worlds
source: https://modrinth.com/mod/mc-worlds
tags: mod, Worlds, 多世界, 管理, 指令
---
用途：Worlds（mc-worlds，Modrinth 官网 README）多世界/世界组管理命令；/worlds 与相关 /gamerule 需要 OP 等级 2。
Java 语法：
- /worlds create <id> [seed] — 创建一个主世界；不带命名空间的 id 会自动加 minecraft: 命名空间。
- /worlds create <id> from-preset <preset> [dimension] [seed] — 按世界预设创建（如 minecraft:flat、minecraft:amplified）。
- /worlds create <id> from-dimension <type> [seed] — 按维度类型创建（如 minecraft:the_nether、minecraft:the_end）。
- /worlds import <id> <folder> [<dimension>|all] — 导入已有世界（文件夹或 zip；含临时导入形式），详见 README。
- /worlds tp <id> [players] — 传送到世界出生点。
- /worlds list [loaded|unloaded] — 列出世界；悬停看详情、点击传送。
- /worlds delete <id> — 先把玩家移出再删除世界。
- /worlds settings spawn [here|<x> <y> <z>] — 查看/设置当前世界出生点。
- /worlds settings loadOnStartup [true|false] — 是否在服务器启动时加载当前世界。
- /worlds group [list|create|delete|join|leave|spawn|temp leave ...] — 查看/管理世界组；/worlds group join <group> [main] 会把当前世界加入组并可作为主世界。
- /worlds create temporary <name> ... — 创建临时世界/组；关闭或服务器重启时删除；玩家回原处。
- /gamerule <rule> <value> — 在创建的世界中只作用于该世界，在组中作用于整个组；/gamerule <rule> inherit 让世界规则重新跟随服务端；在世界/组里无参数 /gamerule 列出被改写的规则。
注意：世界组内的下界/末地传送门只在组内互通，玩家数据（背包/末影箱/经验/成就）按组隔离；跨组切换相当于重新登录。可用 /execute in <world> run ... 在别的世界执行命令。日常开新世界、删世界、改出生点都需 OP，普通玩家不能使用。
来源：https://modrinth.com/mod/mc-worlds（Modrinth 页面/README）
