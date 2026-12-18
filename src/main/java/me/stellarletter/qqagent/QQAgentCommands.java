package me.stellarletter.qqagent;

import java.util.function.Predicate;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.permissions.PermissionCheck;
import net.minecraft.server.permissions.PermissionProviderCheck;
import net.minecraft.server.permissions.Permissions;

/** {@code /qqagent status}, restricted to GAMEMASTERS (OP level 2 and above). */
public final class QQAgentCommands {
    private static final PermissionCheck MANAGE_CHECK =
            new PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER);

    @SuppressWarnings("unchecked")
    private static final Predicate<CommandSourceStack> MANAGE =
            new PermissionProviderCheck<CommandSourceStack>(MANAGE_CHECK);

    private QQAgentCommands() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("qqagent")
                .requires(MANAGE)
                .then(Commands.literal("status").executes(QQAgentCommands::status))
                .then(Commands.literal("reload").executes(QQAgentCommands::reload))
                .executes(QQAgentCommands::usage));
    }

    private static int usage(CommandContext<CommandSourceStack> context) {
        reply(context.getSource(), "用法：/qqagent status | reload");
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

    private static void reply(CommandSourceStack source, String text) {
        source.sendSuccess(() -> Component.literal("[QQAgent] " + text), false);
    }
}
