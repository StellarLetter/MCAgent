package me.stellarletter.mcagent;

import java.util.Set;
import java.util.function.Predicate;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;

import net.fabricmc.fabric.api.permission.v1.PermissionContext;
import net.fabricmc.fabric.api.permission.v1.PermissionPredicates;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.server.permissions.PermissionCheck;
import net.minecraft.server.permissions.PermissionProviderCheck;
import net.minecraft.server.permissions.Permissions;

/**
 * {@code /mcagent} command tree and the player-only {@code /sudo} gateway
 * command. Management subcommands require GAMEMASTERS (OP level 2+), {@code auth}
 * is console/RCON-only, {@code bind} must be run by the in-game player who wants
 * to bind their account (no OP needed), and {@code /sudo} authorization is
 * checked by the server (the account must be bound to an authenticated owner/admin).
 */
public final class MCAgentCommands {
    private static final PermissionCheck MANAGE_CHECK =
            new PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER);
    private static final Set<String> CONSOLE_NAMES = Set.of("Server", "Rcon");

    @SuppressWarnings("unchecked")
    private static final Predicate<CommandSourceStack> MANAGE =
            new PermissionProviderCheck<CommandSourceStack>(MANAGE_CHECK);

    /**
     * The console and RCON both use the server-console name and the OWNER
     * permission set. In-game players (even OP level 4) and command blocks
     * fail at least one of these checks; functions inherit their invoking source.
     *
     * Fabric's command API rejects arbitrary lambda predicates, so this must
     * stay wrapped by Fabric's PermissionPredicates.custom.
     */
    static final Predicate<CommandSourceStack> CONSOLE_ONLY = PermissionPredicates.custom(context -> {
        CommandSourceStack source = context.get(PermissionContext.COMMAND_SOURCE_STACK);
        return isConsoleSource(source);
    }, false);

    /**
     * Only a real in-game player can bind: console/RCON/command blocks have no
     * Minecraft account of their own. Ordinary players (no OP) are allowed.
     * Must stay wrapped by Fabric's PermissionPredicates.custom.
     */
    static final Predicate<CommandSourceStack> PLAYER_ONLY = PermissionPredicates.custom(context -> {
        CommandSourceStack source = context.get(PermissionContext.COMMAND_SOURCE_STACK);
        return source != null && source.isPlayer() && source.getPlayer() != null;
    }, false);

    private static boolean isConsoleSource(CommandSourceStack source) {
        if (source == null) {
            return false;
        }
        String name = source.getTextName();
        return !source.isPlayer()
                && source.getEntity() == null
                && name != null
                && CONSOLE_NAMES.contains(name)
                && LevelBasedPermissionSet.OWNER.equals(source.permissions());
    }

    private MCAgentCommands() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        registerSudo(dispatcher);
        dispatcher.register(Commands.literal("mcagent")
                .then(Commands.literal("status")
                        .requires(MANAGE)
                        .executes(MCAgentCommands::status))
                .then(Commands.literal("reload")
                        .requires(MANAGE)
                        .executes(MCAgentCommands::reload))
                .then(Commands.literal("kb")
                        .requires(MANAGE)
                        .executes(context -> kbStatus(context, false))
                        .then(Commands.literal("list").executes(context -> kbStatus(context, true)))
                        .then(Commands.literal("reload").executes(MCAgentCommands::kbReload))
                        .then(Commands.literal("create")
                                .then(Commands.argument("id", StringArgument.word())
                                        .then(Commands.argument("name", StringArgument.greedyString())
                                                .executes(MCAgentCommands::kbCreate)))))
                .then(Commands.literal("memory")
                        .requires(MANAGE)
                        .executes(context -> memoryStatus(context, true))
                        .then(Commands.literal("list")
                                .executes(context -> memoryList(context, ""))
                                .then(Commands.argument("keyword", StringArgument.greedyString())
                                        .executes(context -> memoryList(context,
                                                StringArgument.getString(context, "keyword")))))
                        .then(Commands.literal("forget")
                                .then(Commands.argument("id", StringArgument.word())
                                        .executes(MCAgentCommands::memoryForget)))
                        .then(Commands.literal("purge")
                                .then(Commands.argument("target", StringArgument.word())
                                        .executes(context -> memoryPurge(context, false))
                                        .then(Commands.literal("confirm")
                                                .executes(context -> memoryPurge(context, true)))))
                        .then(Commands.literal("reload").executes(MCAgentCommands::memoryReload))
                        .then(Commands.literal("clear-sessions").executes(MCAgentCommands::memoryClearSessions)))
                .then(Commands.literal("auth")
                        .requires(CONSOLE_ONLY)
                        .executes(MCAgentCommands::authUsage)
                        .then(Commands.argument("code", StringArgument.word())
                                .executes(context -> auth(context, null))
                                .then(Commands.argument("role", StringArgument.word())
                                        .executes(context -> auth(context,
                                                StringArgument.getString(context, "role"))))))
                .then(Commands.literal("bind")
                        .requires(PLAYER_ONLY)
                        .executes(MCAgentCommands::bindUsage)
                        .then(Commands.argument("code", StringArgument.word())
                                .executes(MCAgentCommands::bind)))
                .executes(MCAgentCommands::usage));
    }

    private static void registerSudo(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("sudo")
                .requires(PLAYER_ONLY)
                .executes(MCAgentCommands::sudoUsage)
                .then(Commands.argument("request", StringArgument.greedyString())
                        .executes(MCAgentCommands::sudoRequest)));
    }

    private static int sudoUsage(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            source.sendFailure(Component.literal("[MCAgent] /sudo 只能由游戏内玩家执行"));
            return 0;
        }
        String reason = MCAgentServer.requestGameSudo(player.getUUID(), player.getName().getString(), "");
        source.sendFailure(Component.literal("[MCAgent] "
                + (reason == null ? "用法：/sudo <请求内容>" : reason)));
        return 0;
    }

    private static int sudoRequest(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            source.sendFailure(Component.literal("[MCAgent] /sudo 只能由游戏内玩家执行"));
            return 0;
        }
        String request = StringArgument.getString(context, "request");
        String reason = MCAgentServer.requestGameSudo(player.getUUID(), player.getName().getString(), request);
        if (reason != null) {
            source.sendFailure(Component.literal("[MCAgent] " + reason));
            return 0;
        }
        return 1;
    }

    private static int usage(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        StringBuilder text = new StringBuilder();
        if (PLAYER_ONLY.test(source)) {
            text.append("/mcagent bind <回执号>");
        }
        if (MANAGE.test(source)) {
            if (!text.isEmpty()) {
                text.append(" | ");
            }
            text.append("/mcagent status | reload | kb [list|reload|create <id> <名称>] | "
                    + "memory [list [关键词]|forget <id>|purge <玩家名|groupOpenId|memberOpenId> [confirm]|reload|clear-sessions]");
        }
        if (CONSOLE_ONLY.test(source)) {
            if (!text.isEmpty()) {
                text.append(" | ");
            }
            text.append("/mcagent auth <回执号> [owner|admin]");
        }
        if (text.isEmpty()) {
            text.append("没有可用子命令");
        }
        reply(source, "用法：" + text);
        return 1;
    }

    private static int authUsage(CommandContext<CommandSourceStack> context) {
        reply(context.getSource(), "用法：/mcagent auth <回执号> [owner|admin]（仅服务端控制台/RCON）");
        return 0;
    }

    private static int bindUsage(CommandContext<CommandSourceStack> context) {
        reply(context.getSource(), "用法：/mcagent bind <回执号>（在游戏内由需要绑定的玩家本人执行，回执由 QQ 机器人给出）");
        return 0;
    }

    private static int bind(CommandContext<CommandSourceStack> context) {
        MCAgentServer server = MCAgentServer.get();
        if (server == null) {
            context.getSource().sendFailure(Component.literal("MCAgent 尚未初始化（服务器还没启动完成？）"));
            return 0;
        }
        ServerPlayer player = context.getSource().getPlayer();
        if (player == null) {
            context.getSource().sendFailure(Component.literal("[MCAgent] 绑定命令只能由需要绑定的玩家本人在游戏内执行"));
            return 0;
        }
        String receipt = StringArgument.getString(context, "code");
        MCAgentServer.BindResult result = server.bindQQ(receipt, player.getUUID(),
                player.getScoreboardName());
        if (!result.ok()) {
            context.getSource().sendFailure(Component.literal("[MCAgent] " + result.message()));
            return 0;
        }
        reply(context.getSource(), result.message());
        return 1;
    }

    private static int auth(CommandContext<CommandSourceStack> context, String roleText) {
        MCAgentServer server = MCAgentServer.get();
        if (server == null) {
            context.getSource().sendFailure(Component.literal("MCAgent 尚未初始化（服务器还没启动完成？）"));
            return 0;
        }
        QQAuthRole role = null;
        if (roleText != null) {
            try {
                role = QQAuthRole.parseStrict(roleText);
            } catch (IllegalArgumentException e) {
                context.getSource().sendFailure(Component.literal("[MCAgent] 角色只能是 owner 或 admin"));
                return 0;
            }
        }
        String receipt = StringArgument.getString(context, "code");
        MCAgentServer.AuthApprovalResult result = server.approveAuth(receipt, role);
        if (!result.ok()) {
            context.getSource().sendFailure(Component.literal("[MCAgent] " + result.message()));
            return 0;
        }
        reply(context.getSource(), result.message());
        return 1;
    }

    private static int status(CommandContext<CommandSourceStack> context) {
        MCAgentServer server = MCAgentServer.get();
        if (server == null) {
            context.getSource().sendFailure(Component.literal("MCAgent 尚未初始化（服务器还没启动完成？）"));
            return 0;
        }
        reply(context.getSource(), server.statusText());
        return 1;
    }

    private static int reload(CommandContext<CommandSourceStack> context) {
        if (MCAgentServer.get() == null) {
            context.getSource().sendFailure(Component.literal("MCAgent 尚未初始化（服务器还没启动完成？）"));
            return 0;
        }
        MCAgentServer.requestReload();
        reply(context.getSource(), "已提交配置重载和网关重连，稍后用 /mcagent status 查看结果");
        return 1;
    }

    private static int kbStatus(CommandContext<CommandSourceStack> context, boolean detail) {
        MCAgentServer server = MCAgentServer.get();
        if (server == null) {
            context.getSource().sendFailure(Component.literal("MCAgent 尚未初始化（服务器还没启动完成？）"));
            return 0;
        }
        reply(context.getSource(), server.knowledgeStatusText(detail));
        return 1;
    }

    private static int kbReload(CommandContext<CommandSourceStack> context) {
        MCAgentServer server = MCAgentServer.get();
        if (server == null) {
            context.getSource().sendFailure(Component.literal("MCAgent 尚未初始化（服务器还没启动完成？）"));
            return 0;
        }
        if (!server.requestKnowledgeReload()) {
            context.getSource().sendFailure(Component.literal("[MCAgent] 知识库未启用或 MCAgent 未运行，无法重载"));
            return 0;
        }
        reply(context.getSource(), "已提交知识库重载（不重连 QQ 网关）；稍后用 /mcagent kb 查看结果");
        return 1;
    }

    private static int kbCreate(CommandContext<CommandSourceStack> context) {
        MCAgentServer server = MCAgentServer.get();
        if (server == null) {
            context.getSource().sendFailure(Component.literal("MCAgent 尚未初始化（服务器还没启动完成？）"));
            return 0;
        }
        String id = StringArgument.getString(context, "id");
        String name = StringArgument.getString(context, "name");
        KnowledgeBaseStore.CreateResult result = server.createKnowledgeBase(id, name);
        if (!result.ok()) {
            context.getSource().sendFailure(Component.literal("[MCAgent] " + result.message()));
            return 0;
        }
        reply(context.getSource(), result.message() + "（知识库重载已提交；用 /mcagent kb list 查看）");
        return 1;
    }

    private static int memoryStatus(CommandContext<CommandSourceStack> context, boolean detail) {
        MCAgentServer server = MCAgentServer.get();
        if (server == null) {
            context.getSource().sendFailure(Component.literal("MCAgent 尚未初始化（服务器还没启动完成？）"));
            return 0;
        }
        reply(context.getSource(), server.memoryStatusText(detail));
        return 1;
    }

    private static int memoryList(CommandContext<CommandSourceStack> context, String keyword) {
        MCAgentServer server = MCAgentServer.get();
        if (server == null) {
            context.getSource().sendFailure(Component.literal("MCAgent 尚未初始化（服务器还没启动完成？）"));
            return 0;
        }
        reply(context.getSource(), server.memoryListText(keyword, 20));
        return 1;
    }

    private static int memoryForget(CommandContext<CommandSourceStack> context) {
        MCAgentServer server = MCAgentServer.get();
        if (server == null) {
            context.getSource().sendFailure(Component.literal("MCAgent 尚未初始化（服务器还没启动完成？）"));
            return 0;
        }
        String id = StringArgument.getString(context, "id");
        reply(context.getSource(), server.memoryForgetText(id));
        return 1;
    }

    private static int memoryPurge(CommandContext<CommandSourceStack> context, boolean confirm) {
        MCAgentServer server = MCAgentServer.get();
        if (server == null) {
            context.getSource().sendFailure(Component.literal("MCAgent 尚未初始化（服务器还没启动完成？）"));
            return 0;
        }
        String target = StringArgument.getString(context, "target");
        reply(context.getSource(), server.memoryPurgeText(target, confirm));
        return 1;
    }

    private static int memoryReload(CommandContext<CommandSourceStack> context) {
        MCAgentServer server = MCAgentServer.get();
        if (server == null) {
            context.getSource().sendFailure(Component.literal("MCAgent 尚未初始化（服务器还没启动完成？）"));
            return 0;
        }
        if (!server.requestMemoryReload()) {
            context.getSource().sendFailure(Component.literal("[MCAgent] 记忆未启用或 MCAgent 未运行，无法重载"));
            return 0;
        }
        reply(context.getSource(), "已提交记忆重载（不重连 QQ 网关）；稍后用 /mcagent memory 查看结果");
        return 1;
    }

    private static int memoryClearSessions(CommandContext<CommandSourceStack> context) {
        MCAgentServer server = MCAgentServer.get();
        if (server == null) {
            context.getSource().sendFailure(Component.literal("MCAgent 尚未初始化（服务器还没启动完成？）"));
            return 0;
        }
        reply(context.getSource(), server.memoryClearSessionsText());
        return 1;
    }

    private static void reply(CommandSourceStack source, String text) {
        source.sendSuccess(() -> Component.literal("[MCAgent] " + text), false);
    }
}
