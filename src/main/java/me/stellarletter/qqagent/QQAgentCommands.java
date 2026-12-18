package me.stellarletter.qqagent;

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
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.server.permissions.PermissionCheck;
import net.minecraft.server.permissions.PermissionProviderCheck;
import net.minecraft.server.permissions.Permissions;

/** {@code /qqagent status}, restricted to GAMEMASTERS (OP level 2 and above). */
public final class QQAgentCommands {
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

    private QQAgentCommands() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("qqagent")
                .requires(MANAGE)
                .then(Commands.literal("status").executes(QQAgentCommands::status))
                .then(Commands.literal("reload").executes(QQAgentCommands::reload))
                .then(Commands.literal("kb")
                        .executes(context -> kbStatus(context, false))
                        .then(Commands.literal("list").executes(context -> kbStatus(context, true)))
                        .then(Commands.literal("reload").executes(QQAgentCommands::kbReload))
                        .then(Commands.literal("create")
                                .then(Commands.argument("id", StringArgument.word())
                                        .then(Commands.argument("name", StringArgument.greedyString())
                                                .executes(QQAgentCommands::kbCreate)))))
                .then(Commands.literal("auth")
                        .requires(CONSOLE_ONLY)
                        .executes(QQAgentCommands::authUsage)
                        .then(Commands.argument("code", StringArgument.word())
                                .executes(context -> auth(context, null))
                                .then(Commands.argument("role", StringArgument.word())
                                        .executes(context -> auth(context,
                                                StringArgument.getString(context, "role"))))))
                .executes(QQAgentCommands::usage));
    }

    private static int usage(CommandContext<CommandSourceStack> context) {
        String text = CONSOLE_ONLY.test(context.getSource())
                ? "用法：/qqagent status | reload | kb [list|reload|create <id> <名称>] | auth <回执号> [owner|admin]"
                : "用法：/qqagent status | reload | kb [list|reload|create <id> <名称>]";
        reply(context.getSource(), text);
        return 1;
    }

    private static int authUsage(CommandContext<CommandSourceStack> context) {
        reply(context.getSource(), "用法：/qqagent auth <回执号> [owner|admin]（仅服务端控制台/RCON）");
        return 0;
    }

    private static int auth(CommandContext<CommandSourceStack> context, String roleText) {
        QQAgentServer server = QQAgentServer.get();
        if (server == null) {
            context.getSource().sendFailure(Component.literal("QQAgent 尚未初始化（服务器还没启动完成？）"));
            return 0;
        }
        QQAuthRole role = null;
        if (roleText != null) {
            try {
                role = QQAuthRole.parseStrict(roleText);
            } catch (IllegalArgumentException e) {
                context.getSource().sendFailure(Component.literal("[QQAgent] 角色只能是 owner 或 admin"));
                return 0;
            }
        }
        String receipt = StringArgument.getString(context, "code");
        QQAgentServer.AuthApprovalResult result = server.approveAuth(receipt, role);
        if (!result.ok()) {
            context.getSource().sendFailure(Component.literal("[QQAgent] " + result.message()));
            return 0;
        }
        reply(context.getSource(), result.message());
        return 1;
    }

    private static int status(CommandContext<CommandSourceStack> context) {
        QQAgentServer server = QQAgentServer.get();
        if (server == null) {
            context.getSource().sendFailure(Component.literal("QQAgent 尚未初始化（服务器还没启动完成？）"));
            return 0;
        }
        reply(context.getSource(), server.statusText());
        return 1;
    }

    private static int reload(CommandContext<CommandSourceStack> context) {
        if (QQAgentServer.get() == null) {
            context.getSource().sendFailure(Component.literal("QQAgent 尚未初始化（服务器还没启动完成？）"));
            return 0;
        }
        QQAgentServer.requestReload();
        reply(context.getSource(), "已提交配置重载和网关重连，稍后用 /qqagent status 查看结果");
        return 1;
    }

    private static int kbStatus(CommandContext<CommandSourceStack> context, boolean detail) {
        QQAgentServer server = QQAgentServer.get();
        if (server == null) {
            context.getSource().sendFailure(Component.literal("QQAgent 尚未初始化（服务器还没启动完成？）"));
            return 0;
        }
        reply(context.getSource(), server.knowledgeStatusText(detail));
        return 1;
    }

    private static int kbReload(CommandContext<CommandSourceStack> context) {
        QQAgentServer server = QQAgentServer.get();
        if (server == null) {
            context.getSource().sendFailure(Component.literal("QQAgent 尚未初始化（服务器还没启动完成？）"));
            return 0;
        }
        if (!server.requestKnowledgeReload()) {
            context.getSource().sendFailure(Component.literal("[QQAgent] 知识库未启用或 QQAgent 未运行，无法重载"));
            return 0;
        }
        reply(context.getSource(), "已提交知识库重载（不重连 QQ 网关）；稍后用 /qqagent kb 查看结果");
        return 1;
    }

    private static int kbCreate(CommandContext<CommandSourceStack> context) {
        QQAgentServer server = QQAgentServer.get();
        if (server == null) {
            context.getSource().sendFailure(Component.literal("QQAgent 尚未初始化（服务器还没启动完成？）"));
            return 0;
        }
        String id = StringArgument.getString(context, "id");
        String name = StringArgument.getString(context, "name");
        KnowledgeBaseStore.CreateResult result = server.createKnowledgeBase(id, name);
        if (!result.ok()) {
            context.getSource().sendFailure(Component.literal("[QQAgent] " + result.message()));
            return 0;
        }
        reply(context.getSource(), result.message() + "（知识库重载已提交；用 /qqagent kb list 查看）");
        return 1;
    }

    private static void reply(CommandSourceStack source, String text) {
        source.sendSuccess(() -> Component.literal("[QQAgent] " + text), false);
    }
}
