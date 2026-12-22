# Paper 插件版（0.16.1）

MCAgent 同时提供 Paper 插件版：行为、配置、数据格式与 Fabric 版一致（以 README 为准），差别在平台接入层与数据位置——Paper 使用 Bukkit 插件数据目录 `plugins/MCAgent/`（`mcagent.json` 与全部数据平铺于此），Fabric 仍为 `plugins/MCAgent/mcagent.json` + `plugins/MCAgent/**`。
Fabric 主工程版本保持 0.14.1；Paper 子工程版本 0.16.1，产物 `MCAgent-Paper-0.16.1.jar`。纯服务端插件，不需要客户端 mod。

## 代码复用与目录

- `paper/` 是独立 Gradle 子工程（自己的 `settings.gradle.kts`、`build.gradle.kts`、`gradle.properties`），复用仓库根 `gradlew.bat`：`.\gradlew.bat -p paper build`，要求 Java 25。
- `paper` 的 main sourceSet 复用根工程 `src/main/java` 中除 8 个平台耦合文件外的全部源文件（`MCAgentMod`、`MCAgentCommands`、`MCAgentServer`、`ExecuteGameCommandTool`、`ListPlayersTool`、`ServerStatusTool`、`ToolContext`、`ToolExecutor`）；根工程共 63 个源文件，这 8 个类由 `paper/src/main/java` 中同包同名的 Paper 实现替代（`MCAgentMod` 对应 `MCAgentPlugin` + `GameChatListener`），其余 55 个源文件（Agent 循环、模型客户端、QQ 网关、附件、知识库、记忆、工作区、绑定/认证等）原样共享。
- resources 复用 `src/main/resources`（只排除 `fabric.mod.json`）：`mcagent/kb-defaults/**`、`manifest.txt` 与默认提示词内容都不复制、不改动，与 Fabric 版是同一份资源；`plugin.yml` 由 Paper 子工程提供。
- 测试复用 `src/test/java` 中除 `MCAgentCommandsTest`、`ExecuteGameCommandToolTest` 外的全部测试；这两个依赖 Fabric 命令树 Bootstrap / NMS 命令源，平台相关测试由 `paper/src/test/java` 提供。
- 依赖：`io.papermc.paper:paper-api:26.4.1.build.81-alpha`（compileOnly，仓库 `https://repo.papermc.io/repository/maven-public/`，运行时由 Paper 提供 API/Adventure/Gson/slf4j/Guava）；JCodec 0.2.5（`jcodec` + `jcodec-javase`）不重定位、整包打进插件 jar（与 Fabric 的 jar-in-jar 等价），供视频首帧解码。`verifyPluginJar` 在构建时检查 jar 含入口类、平台类、JCodec 类与 `mcagent/kb-defaults/manifest.txt`，且不含 `fabric.mod.json` 或 Fabric 入口。
- 安装：把 `MCAgent-Paper-0.16.1.jar` 放进 Paper 服务端 `plugins/`。不需要 Fabric Loader / Fabric API。

## 平台层映射

| 职责 | Fabric 版 | Paper 版 |
|---|---|---|
| 入口与生命周期 | `MCAgentMod`（`ModInitializer`；`SERVER_STARTED` → `MCAgentServer.bootstrap`，`SERVER_STOPPING` → `stop`） | `MCAgentPlugin`（`JavaPlugin`；`onEnable` 设置 `/mcagent`、`/sudo` 执行器/补全、注册聊天监听并 `MCAgentServer.bootstrap(this)`；`onDisable` → `MCAgentServer.stop()`） |
| 指令 | `MCAgentCommands`（Brigadier 命令树 + Fabric 权限谓词） | `MCAgentCommands`（`plugin.yml` + `CommandExecutor` + `TabCompleter`） |
| 聊天入口 | `ServerMessageEvents.CHAT_MESSAGE`（`ChatType.CHAT`，`signedContent()`） | `GameChatListener`（`AsyncChatEvent`，`originalMessage()` 的 Adventure Component 转纯文本） |
| 控制器 | `MCAgentServer(MinecraftServer, config)`；`getServerDirectory()`、`server.execute`、`executeIfPossible`、`broadcastSystemMessage` | `MCAgentServer(MCAgentPlugin)`；数据目录 = `plugin.getDataFolder()`（`plugins/MCAgent`），服务器根 = `plugins` 目录的父目录；`GlobalRegionScheduler` 调度主线程任务；回复在主线程发送给在线玩家与控制台 |
| 工具主线程调度 | `ToolExecutor(..., server, server::execute, ...)` | `ToolExecutor(..., plugin, runnable -> plugin.getServer().getGlobalRegionScheduler().execute(plugin, runnable), ...)` |
| 工具上下文 | `ToolContext(MinecraftServer, AgentRequest)` | `ToolContext(MCAgentPlugin, AgentRequest)`，`server()` 返回 `plugin.getServer()` |
| 游戏指令 | `ExecuteGameCommandTool`：`performPrefixedCommand` + 自定义 `CommandSource`/`CommandResultCallback` | `ExecuteGameCommandTool`：`Server.dispatchCommand` + 控制台等价发送者，捕获反馈文本 |
| 玩家列表 | `PlayerList.getPlayers()` → `ServerPlayer.getScoreboardName()` | `Bukkit.getOnlinePlayers()` → `Player.getName()` |
| 服务器状态 | `getAverageTickTimeNanos` 推导 TPS/MSPT、`PlayerList` 人数 | `getTPS()[0]`（1 分钟平均）、`getAverageTickTime()`、`getOnlinePlayers().size()`、`getMaxPlayers()` |

## 指令与权限

- `plugin.yml` 声明 `name: MCAgent`、`main: me.stellarletter.mcagent.MCAgentPlugin`、`api-version: '26.4'`、命令 `/mcagent` 与 `/sudo`，以及权限 `mcagent.admin`（`default: op`）。
- 子命令集合、参数形状与提示文案与 Fabric 版一致：
  - 管理子命令 `status`、`reload`、`kb [list|reload|create <id> <名称>]`、`memory [list [关键词]|forget <id>|purge <目标> [confirm]|reload|clear-sessions]` 需要 `mcagent.admin`；控制台/RCON 始终通过。Fabric 版检查 OP 等级 ≥ 2（GAMEMASTERS）；Paper 版不读取 OP 等级，默认 OP 拥有该权限，可由权限插件收回或授予。
  - `auth <回执号> [owner|admin]` 只允许服务端控制台/RCON（`ConsoleCommandSender` / `RemoteConsoleCommandSender`）；玩家、命令方块执行时按不可用子命令处理（显示用法）。
  - `bind <回执号>` 只允许真实玩家（`Player`），不要求 OP/权限；控制台等按不可用处理。
  - `/sudo <请求>` 只允许真实玩家；授权由 `MCAgentServer.requestGameSudo` 按“游戏账号 UUID → bindings.json → auth.json 角色”判定，OP 本身不授权；拒绝只回复执行者本人。
- Tab 补全按同样的权限过滤（`MCAgentCommands.topLevelSubcommands` / `complete`），未知参数不提供补全。

## 聊天与回复

- `GameChatListener` 监听 `AsyncChatEvent`（`MONITOR`，忽略已取消事件），读取 `originalMessage()`（与 Fabric 的 `signedContent()` 对齐，其他插件对 `message()` 的改写不影响 MCAgent），忽略空白消息，只把玩家 UUID、名字、纯文本交给 `MCAgentServer.onGameChat`；`MCAgentServer` 只调用 `GameChatService.offer` 入队，事件线程不做模型、网络或磁盘操作。
- 后续 @ 识别、限流、直接轮/全量消息分流、主动激活、会话与身份判定全部复用共享代码（见 docs/game-chat.md）。
- 游戏内回复由 `MCAgentServer.broadcastGameMessage` 在 `GlobalRegionScheduler` 上执行：向所有在线玩家 `sendMessage(Component)` 并同时发给控制台，文本为 `[<botNames 第一个名字>] ...`（默认 `[MCAgent] ...`）；不转发 QQ，失败不补发兜底文本。QQ 侧回复链路不变。

## 线程边界

- 线程名称与职责保持不变：`MCAgent-Worker`（单线程、队列 32）、`MCAgent-Memory`、`MCAgent-GameChat`、`MCAgent-GameMessages`、`MCAgent-GroupMessages`、`MCAgent-Gateway`、`MCAgent-Send`、`MCAgent-Lifecycle`。
- 需要服务器状态的工具不再走 Fabric 的 `server.execute`，改为 `GlobalRegionScheduler.execute`（Paper 的主线程/全局区域线程）；`ToolExecutor` 仍从 worker 等待并在 `agent.toolTimeoutSeconds` 超时后返回工具错误。
- 模型调用、QQ WSS/REST、附件下载/解码、记忆与工作区文件读写、知识库检查都不在主线程；游戏聊天事件只入队。

## 工具适配

- `execute_game_command`：知识库必读门禁（`CommandRoots` / `KnowledgeBaseStore`）、白名单与 sudo 判定、命令文本归一化（去普通前导 `/`，保留 WorldEdit `//`）与 Fabric 版完全相同，命令仍只通过知识库 `mc-commands` 的指令根门禁执行。
  - 执行发生在 `GlobalRegionScheduler` 上，使用 `Server.dispatchCommand` 与一个“控制台等价”发送者（Paper 内部 `io.papermc.paper.commands.FeedbackForwardingSender`：OWNER 权限集、`isOp=true`、名称 `FeedbackForwardingSender`；服务端的 `VanillaCommandWrapper` 把命令反馈转成 Adventure Component，插件把纯文本收集起来）。
  - 返回 `{mode, command_id?, success, result, output, error?}`；`success` 表示命令被成功分发并执行（解析通过、无异常；不反映命令自身的返回成败），`result` 在 Paper 上随之为 `1`/`0`（Fabric 版是命令回调返回的整数结果），`output` 最多 4000 字符，截断时末尾有 `[output truncated]`。解析/执行抛出 `CommandException` 时 `success=false` 且 `error` 写 `command dispatch failed: ...`。
  - 该内部类通过反射获取，不属于 paper-api；若未来 Paper 移除或改名，插件自动退化为用真实控制台发送者执行（命令仍会执行，`output` 为空，`success` 取 `dispatchCommand` 返回值），并只记录一次警告日志。
  - 发送者是控制台等价对象（`ServerCommandSender` 子类，拥有控制台权限集），但不是 `ConsoleCommandSender` 实例；原版命令与普通插件命令按最高权限执行，个别以 `sender instanceof ConsoleCommandSender` 判断“仅控制台”的第三方插件命令可能拒绝执行。这类命令的可用性以测试服实际结果为准。
- `list_players`：返回 `count` 与排序后的在线玩家名 `players`；不返回 UUID、IP、坐标或背包。
- `get_server_status`：返回 `online`、`maxPlayers`、`tps`、`mspt`、`uptimeSeconds`。`tps` 取 Paper `getTPS()[0]`（1 分钟平均，夹在 0–20），`mspt` 取 `getAverageTickTime()`，`uptimeSeconds` 从插件启用（`onEnable`）时刻算起。纯组装逻辑在 `ServerStatusTool.snapshot(...)`，无服务器也可测。
- 工具开关、可用性（主动轮/游戏轮互斥、`request_qq_auth`/`request_qq_bind` 在游戏轮隐藏等）与超时行为复用共享代码，未改动。

## 配置与数据路径

- Paper 使用 Bukkit 标准插件数据目录 `<服务器根>/plugins/MCAgent`（`plugin.getDataFolder()`）。配置与全部运行数据平铺在该目录：
  - `mcagent.json`（配置，含密钥）；
  - `system-prompt.txt`、`user-message.txt`（提示词）；
  - `auth.json`、`bindings.json`、`proactive-state.json`；
  - `memory/`（`memories.json`、`sessions.json`、`summaries.json`）、`group-messages/`、`game-messages/`、`kb/`、`workspace/{shared,safe}`。
- 详细日志仍为 `<服务器根>/logs/mcagent-detailed.log`（`agent.detailedLogFile` 相对服务器根解析，绝对路径也接受）。
- 服务器根取 `plugins` 目录的父目录，用于详细日志、`scope=any` 边界和 `agent.workspace.rootDir` 越界检查。Paper 上相对 `rootDir` 以 `plugins/MCAgent` 为基准；默认（共享配置里的 `mcagent/workspace`，Paper 自动映射为 `workspace`）为 `plugins/MCAgent/workspace`，配置无效或越界时也回退到该目录。
- Fabric 版路径不变：`plugins/MCAgent/mcagent.json` 与 `plugins/MCAgent/**`（相对 `rootDir` 以 `config/` 为基准）。两版配置 JSON 格式、知识库、记忆、会话、工作区、认证/绑定数据格式相同，知识库与默认提示词资源只有一份。
- 迁移：停止 Fabric 服务端（同一个 QQ 机器人 AppID 不能同时被两处网关连接）→ 把 Fabric 服务器根的 `plugins/MCAgent/mcagent.json` 复制为 Paper 服务器根的 `plugins/MCAgent/mcagent.json`，把 `plugins/MCAgent/` 内的全部内容（`system-prompt.txt`、`kb/`、`memory/`、`workspace/` 等）直接复制到 `plugins/MCAgent/` 下 → 按需复制 `logs/mcagent-detailed.log` → 启动 Paper。格式无需转换；知识库、记忆、会话、工作区、认证/绑定均原样可用。0.15.0 及更早 Paper 版使用 `config/`，升级时同样把 `plugins/MCAgent/mcagent.json` 与 `plugins/MCAgent/**` 按上述方式手工移到 `plugins/MCAgent/`；插件不自动迁移旧文件，新位置缺失时生成安全默认配置（`enabled=false`）。Paper 运行目录已存在时不会被默认值覆盖；目录不存在时默认知识库从 Paper jar 内的 `mcagent/kb-defaults/` 释放（与 Fabric 同一份内容）。

## 构建与测试

```powershell
$env:JAVA_HOME = 'D:\Java\jdk-25.0.4.1+1'
$env:GRADLE_USER_HOME = 'D:\Gradle\home'
cd D:\COSMOS\SMP\plugins\MCAgent
.\gradlew.bat -p paper build        # Paper 插件：paper/build/libs/MCAgent-Paper-0.16.1.jar（数据目录 plugins/MCAgent）
.\gradlew.bat test build            # Fabric 主工程：build/libs/MCAgent-0.14.1.jar
```

- Paper 子工程运行 211 个测试：复用 197 个共享测试，加 `PaperCommandsTest`（5：控制台/玩家/管理权限与 Tab 补全、plugin.yml 元数据、打包资源）与 `PaperToolsTest`（9：服务器状态组装、只读 schema、sudo/知识库门禁、JCodec 可加载、数据目录默认值映射）；`verifyPluginJar` 随 `check`/`build` 运行。
- 未被 Paper 构建执行的 Fabric 测试只有 `MCAgentCommandsTest`（Bootstrap + Brigadier 命令树注册/谓词/参数序列化）与 `ExecuteGameCommandToolTest`（NMS 命令源/回调）；Paper 侧的访问规则、补全与门禁由上述 Paper 测试覆盖。
- 真实 Paper 26.4 服务端的启动加载、`/mcagent` 指令、游戏聊天、工具执行与 QQ 联调在独立 Paper 测试服进行；常规构建/测试不启动服务器、不部署。

## 已知限制与风险

- Paper 26.4.x API 处于 alpha，接口可能变化；子工程锁定 `paper-api:26.4.1.build.81-alpha`。`plugin.yml` 的 `api-version` 为 `26.4`：Paper 26.4.1 的当前 API 版本为 26.4.1，`26.4` 可通过其版本校验（不高于当前版本、不低于最低支持版本）；26.4 服务端同样接受。
- `execute_game_command` 的输出捕获依赖 Paper 内部类 `FeedbackForwardingSender`（非 paper-api）；升级 Paper 后可能退化（见“工具适配”），集成测试应确认 `output` 非空。
- 管理权限使用 `mcagent.admin`（默认 OP），不区分 OP 等级；如需只让等级 2+ 的 OP 使用，需通过权限插件配置。
- `/sudo` 通过 `plugin.yml` 注册；若其他插件也注册 `/sudo`，以服务端命令映射为准（与 Fabric 的命令根冲突情况类似），可只使用 `@名字 /sudo ...` 写法。
- 使用 `GlobalRegionScheduler` 以兼容区域线程调度，但只在 Paper 主线程模型下验证；未在 Folia 上测试。
- 默认知识库与默认提示词不因 Paper 版而改变：`kb-defaults/`、`manifest.txt` 与 `MCAgentPrompts` 默认文本仍是同一份资源，Paper 插件只是原样打包（`mc-commands` 中的指令条目也保持不变）。
- Paper 插件不提供自动部署到共享测试服的任务；需手动把 jar 复制到 Paper 测试服 `plugins/` 并重启（先确认没有其他会话在使用该服务器）。
