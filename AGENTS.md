# AGENTS.md — MCAgent 工作区说明

MCAgent：Minecraft 26.4 / Fabric 服务端上的 QQ 群与游戏内聊天 @ 助手，同时提供 Paper 插件版（`paper/` 独立 Gradle 子工程，0.16.1；Fabric 主工程仍为 0.14.1）。设计文档见 `docs/`（Paper 平台层见 `docs/paper.md`），行为以 `README.md` 为准。

## 1. 修改流程：先 fork，完成后合并

**修改前先给方案和编辑范围（2026-12-19 用户新增规范）**：任何对 MCAgent 代码、文档、配置或知识库的修改，动手前先向用户给出方案和编辑范围（要改哪些文件、怎么改、影响什么），得到确认后再实施；只读调研和回答不受限。

**任何改动都不得直接在主工作区（master）进行。** 每个会话/任务从 master 切出独立分支和工作树（git worktree），在独立目录里工作；完成后 rebase、合并回 master，再清理。

```powershell
cd D:\COSMOS\SMP\mods\MCAgent
git worktree add ..\..\.worktrees\MCAgent\<task-slug> -b agent/<task-slug> master
```

- `<task-slug>`：英文小写 + 连字符，能描述任务（如 `memory`、`qq-bind`）。同名分支已存在时加后缀，不要复用它人的分支。
- 工作树固定放在 `D:\COSMOS\SMP\.worktrees\MCAgent\<task-slug>`：在 mod 仓库之外，永不提交。工作树里的 `build/`、`.gradle/` 也不进 git。
- 本仓库无远程，`master` 即主线；创建分支前先看 `git log -1 master` 与 `git worktree list`，其它会话可能刚合并过或正在并行工作。
- 若 master 在你工作期间前进：`git rebase master`，解决冲突并重新构建、复测后再合并。
- 只改自己的分支/工作树；不进去改、不切换、不删除别人的 worktree 和分支。

### 1.1 提交

- 每个逻辑变更一个 commit，格式 `type(scope): 描述`（如 `feat: MCAgent 记忆功能（0.8.0）`、`docs: …`、`fix: …`）。
- 只 `git add` 自己的具体文件，禁止 `git add -A` / `git add .`。
- 不推送远程（除非用户明确要求）；不提交 `build/`、`.gradle/`、日志、密钥、`config/mcagent/*`（含 QQ openid、记忆/会话数据）以及非源码 jar。
- 改完源码要更新 README 与对应 `docs/`；版本号在 `build.gradle.kts` 与 README 同步。

### 1.2 合并

```powershell
# 1. 在 worktree 里：rebase 到最新 master，重新构建通过
cd D:\COSMOS\SMP\.worktrees\MCAgent\<task-slug>
git rebase master
.\gradlew.bat test build

# 2. 在主工作区：确认干净后合并（--no-ff 保留任务边界）
cd D:\COSMOS\SMP\mods\MCAgent
git merge --no-ff agent/<task-slug> -m "merge: <task 摘要>"
git worktree remove ..\..\.worktrees\MCAgent\<task-slug>
```

- 任务未完成或被放弃：保留分支与 worktree，不合并，向用户说明。
- 合并后在主工作区再跑一次 `.\gradlew.bat test build`；需要本地测试服时再从主工作区部署（见 §3）。

## 2. 构建与测试

```powershell
$env:JAVA_HOME = 'D:\Java\jdk-25.0.4.1+1'
$env:GRADLE_USER_HOME = 'D:\Gradle\home'
cd D:\COSMOS\SMP\.worktrees\MCAgent\<task-slug>
.\gradlew.bat test
.\gradlew.bat build
```

- Java 25，Fabric Loader 0.20.1+，Fabric API 0.169.4+26.4，Minecraft 26.4。
- 产物 `build/libs/MCAgent-<version>.jar`。
- 命令树/参数类型变更时，除单测外要保留 `MCAgentCommandsTest` 的 Bootstrap + CommandDispatcher 注册测试（`requires` 只能是 `PermissionProviderCheck` / `PermissionPredicates.custom`，参数必须是 `SerializableArgument`，用 `StringArgument.word()` / `StringArgument.greedyString()` / `getString()`）；`/mcagent` 与 `/sudo` 都要覆盖。
- 测试不启动 Minecraft 服务端；涉及服务端线程的工具执行通过假 executor 验证。
- Paper 插件版：`paper/` 是独立 Gradle 子工程（复用根 wrapper：`.\gradlew.bat -p paper build`），版本 0.16.1，产物 `paper/build/libs/MCAgent-Paper-0.16.1.jar`；Java 25，compileOnly Paper API `26.4.1.build.81-alpha`（repo `https://repo.papermc.io/repository/maven-public/`），JCodec 0.2.5 原样打包进 jar。`paper` 的 sourceSets 复用根工程 `src/main/java`（仅排除 8 个平台耦合文件：`MCAgentMod`、`MCAgentCommands`、`MCAgentServer`、`ExecuteGameCommandTool`、`ListPlayersTool`、`ServerStatusTool`、`ToolContext`、`ToolExecutor`）与 `src/main/resources`（仅排除 `fabric.mod.json`），平台层替代实现放在 `paper/src/main/java` 同包同名类；知识库与默认提示词资源只有一份（根工程），不得复制/改动。改共享源码或资源后须同时跑通 `.\gradlew.bat test build` 与 `.\gradlew.bat -p paper build`；Paper 平台测试为 `PaperCommandsTest`/`PaperToolsTest`，`verifyPluginJar` 会校验 jar 内容。Paper 版没有自动部署任务，不写入共享测试服。

## 3. 部署到本地测试服

- `deployToTestServer` 的目标路径是相对**工程目录**的 `../../server/...`；在 `.worktrees/` 里运行会写到错误位置。**只能在主工作区、合并之后部署。**

```powershell
cd D:\COSMOS\SMP\mods\MCAgent
.\gradlew.bat deployToTestServer
```

- 该任务只复制 jar 到 `D:\COSMOS\SMP\server\26.4-fabric-localtest\mods\`，**不会重启服务器**。
- 同一 mod id 不能同时存在两份 `MCAgent-*.jar`：替换版本前先停服并删除旧 jar（运行中的服务端会锁住旧 jar；Windows 上无法运行时替换）。
- 不擅自重启/停止本地测试服或 DSH；需要重启时先确认没有别的任务在用，并由用户或明确授权后执行。
- 不部署云端，除非用户明确要求。

## 4. 知识库与审批

- 凡改动会影响玩家可见知识的内容（自研 mod 的指令/玩法/权限、服务器地址/端口/官网/QQ群、认证与邀请码规则、世界/对局/活动规则、mod 列表或客户端 mod 要求等），必须同步 `src/main/resources/mcagent/kb-defaults/` 与运行时 `config/mcagent/kb/`。规则见根仓库 `AGENTS.md` §7：
  - 指令根在 `mc-commands` 每个根一条，新增或改名指令根必须补条目（否则 `execute_game_command` 会被门禁拒绝）；同步 `examples/mcagent.example.json` 与 README。
  - **任何 `kb-defaults/` 内容的修改都必须先列出草稿并请求用户审批，批准后再写入**；`server` 库逐条审批。运行时 `config/mcagent/kb/` 的改动同样先征得用户同意。
- 知识库解析失败只产生警告并跳过坏条目/坏库；修改后运行 `gradlew.bat test`（默认知识库测试断言无警告），改完更新 `kb-defaults/manifest.txt`。

## 5. 其他约定

- 线程边界：模型/QQ 网络/游戏聊天不占 Minecraft 主线程；需要游戏状态的工具通过 `server.execute(...)`（Fabric）或 Paper 的 `GlobalRegionScheduler.execute(...)` 回到主线程；不碰游戏状态的记忆与文件工作区工具声明 `runsOnServerThread()=false`，由 agent worker 直接执行。额外的模型调用（记忆摘要/抽取）只在独立低优先级执行器 `MCAgent-Memory` 上进行；游戏聊天入口、全量消息判断分别在 `MCAgent-GameChat`、`MCAgent-GameMessages` 上进行，聊天事件回调只入队。
- 游戏内聊天（0.12.0）：游戏内 `@botNames` 直接轮等同 QQ @，非 @ 消息等同群全量消息；`botNames` 是 QQ 判断器与游戏内共用的唯一称呼配置（默认 `["MCAgent"]`）。游戏全量消息在 `config/mcagent/game-messages/`（运行数据，含玩家名/UUID/聊天文本，不进 git、不公开）；游戏主动轮只能调用 `send_game_message` 发言且 `sudo=false`；游戏身份用伪群 `mcagent:game-chat` + 玩家 UUID，角色由 `bindings.json` → `auth.json` 推导；`/sudo` 玩家专用根命令与 `@名字 /sudo ...` 只对绑定到已认证 owner/admin 的游戏账号生效，OP 本身不授权；游戏回复在主线程广播为 `[<botNames 第一个名字>] ...`（默认 `[MCAgent]`），不转发 QQ；`request_qq_auth`/`request_qq_bind` 在游戏轮次隐藏。
- 消息附件（0.13.0）：QQ 群消息的 `attachments`/`msg_elements` 在 `GroupAtMessage` 解析为有序 parts；附件下载、图片校验/缩放/JPEG 重编码、视频首帧（JCodec 0.2.5，jar-in-jar）与小文本文件摘录只在 `MCAgent-Worker` 线程、模型调用前由 `AttachmentProcessor` 做（不占网关/主线程）；只允许 `agent.attachments.allowedHosts` 的 HTTPS 主机（默认 `multimedia.nt.qq.com.cn`，不跟随重定向、默认 443 端口、无 userinfo），按类型限制字节数、超时与解码像素上限；图片/首帧以 OpenAI 多模态 content parts 发给当前模型且只进本轮请求（不进会话历史），全量消息存储/判断只存 `displayText()` 的附件标记；附件内容是不可信数据，不授予权限；详细日志只记附件元数据，不写 data URL 或完整附件 URL。
- 文件工作区（2026-12-19）：`shared` 任意会话可读写（内容默认不可信）、`safe` 仅认证 owner/admin、`scope=any` 与 `workspace_delete` 仅本轮 sudo 可用且限服务器目录内；权限只由服务端 `AgentRequest.authRole()/sudo()` 判定，不要改成信任模型参数或聊天自称。
- 记忆不是权限：认证、绑定、`/sudo` 只由 `QQAuthStore` / `QQBindStore` / 服务端判定；不要把 `MemoryStore` 接入这些判断。
- 隐私：`config/mcagent/memory/` 下含 QQ openid、对话摘要与用户事实；`config/mcagent/game-messages/` 含玩家名、UUID 与游戏聊天；`logs/mcagent-detailed.log` 含消息全文。这些都是运行数据，不进 git、不公开分享。
- 群全量消息与主动激活（0.10.0）：`config/mcagent/group-messages/` 与 `config/mcagent/proactive-state.json` 是运行数据（前者含 QQ 消息与 openid），不进 git、不公开分享。全量消息的写盘与“是否提到机器人”的模型判断只在独立低优先级线程 `MCAgent-GroupMessages` 上进行（网关回调只入队，不占网关/主线程）；命中后在原 `MCAgent-Worker` 上执行主动轮次（`AgentRequest.proactive=true`、系统强制 `sudo=false`，不解析 `/sudo` 前缀）；`send_group_message` 只在 QQ 主动轮可见/可用（游戏主动轮用 `send_game_message`，两者按 `AgentRequest.isGame()` 互斥），目标渠道取自服务端请求，模型只能传 `text`；主动消息不带 `msg_id`，必须经 `ProactiveMessageLimiter`（Bot 30/分默认、群 20/分、群 1000/日）并支持平台错误码回显。模型未调用该工具时不向群里发任何文本，主动轮失败不回复兜底消息。
- 群 @ 事件（0.14.0）：QQ 现在把群 @ 消息作为 `GROUP_MESSAGE_CREATE` 推送，`mentions[].is_you=true` 标记 @ 机器人；网关把这类消息按 @ 直接轮处理（即使 `groupMessages.enabled=false`）并去掉正文里机器人自己的 `<@...>` 标签，`GROUP_AT_MESSAGE_CREATE` 继续兼容，两种事件同时到达按 `msg_id` 去重。全量路径仍会拿到该消息（落盘作上下文），但已按 @ 处理的消息不参与激活判断。
- Paper 数据目录：Paper 版配置与全部运行数据直接位于 `plugins/MCAgent/`（`mcagent.json`、提示词、`kb/`、`memory/`、`workspace/`、`group-messages/`、`game-messages/`、`proactive-state.json`、`auth.json`、`bindings.json`），日志仍在 `<服务器根>/logs/mcagent-detailed.log`；Fabric 版仍是 `config/mcagent.json` + `config/mcagent/**`。共享代码接收数据目录本身（不自行追加 `mcagent/`）：Fabric 的 `MCAgentServer` 传入 `config/mcagent`，Paper 的传入 `getDataFolder()`。相对 `workspace.rootDir` 在 Fabric 相对 `config/`、在 Paper 相对 `plugins/MCAgent/`（共享默认值 `mcagent/workspace` 在 Paper 映射为 `workspace`）。Paper 旧位置的 `config/mcagent*` 不自动迁移。
- 配置文件含密钥（`config/mcagent.json`；Paper 为 `plugins/MCAgent/mcagent.json`），不要提交；首次启动生成的默认配置是安全的（`enabled=false`）。
- 发现本文件与现状不符时顺手修正，并在提交信息里说明。
