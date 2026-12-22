package me.stellarletter.mcagent;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.command.RemoteConsoleCommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import net.kyori.adventure.text.Component;

/**
 * Paper implementation of {@code /mcagent} and the player-only {@code /sudo}
 * gateway command. Management subcommands require {@code mcagent.admin}
 * (default OP; console/RCON always pass), {@code auth} is console/RCON-only,
 * {@code bind} must be run by the in-game player who wants to bind their
 * account (no OP needed), and {@code /sudo} authorization is checked by the
 * server (the account must be bound to an authenticated owner/admin).
 */
public final class MCAgentCommands implements CommandExecutor, TabCompleter {
    static final String ADMIN_PERMISSION = "mcagent.admin";
    private static final String NOT_INITIALIZED = "MCAgent 尚未初始化（服务器还没启动完成？）";
    private static final List<String> MANAGE_SUBCOMMANDS = List.of("status", "reload", "kb", "memory");
    private static final List<String> KB_SUBCOMMANDS = List.of("list", "reload", "create");
    private static final List<String> MEMORY_SUBCOMMANDS =
            List.of("list", "forget", "purge", "reload", "clear-sessions");
    private static final List<String> AUTH_ROLES = List.of("owner", "admin");

    /** Who is asking, computed once per command/completion call. */
    record Access(boolean console, boolean player, boolean manage) {
    }

    static Access accessOf(CommandSender sender) {
        boolean console = sender instanceof ConsoleCommandSender || sender instanceof RemoteConsoleCommandSender;
        boolean player = sender instanceof Player;
        boolean manage = console || sender.hasPermission(ADMIN_PERMISSION);
        return new Access(console, player, manage);
    }

    /** Top-level /mcagent completions; also documents which subcommands each kind of sender may use. */
    static List<String> topLevelSubcommands(Access access) {
        List<String> result = new ArrayList<>();
        if (access.manage()) {
            result.addAll(MANAGE_SUBCOMMANDS);
        }
        if (access.console()) {
            result.add("auth");
        }
        if (access.player()) {
            result.add("bind");
        }
        return List.copyOf(result);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if ("sudo".equalsIgnoreCase(command.getName())) {
            sudo(sender, args);
            return true;
        }
        Access access = accessOf(sender);
        if (args.length == 0) {
            usage(sender, access);
            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "status" -> {
                if (access.manage()) {
                    status(sender);
                } else {
                    usage(sender, access);
                }
            }
            case "reload" -> {
                if (access.manage()) {
                    reload(sender);
                } else {
                    usage(sender, access);
                }
            }
            case "kb" -> {
                if (access.manage()) {
                    kb(sender, args, access);
                } else {
                    usage(sender, access);
                }
            }
            case "memory" -> {
                if (access.manage()) {
                    memory(sender, args, access);
                } else {
                    usage(sender, access);
                }
            }
            case "auth" -> {
                if (access.console()) {
                    auth(sender, args, access);
                } else {
                    usage(sender, access);
                }
            }
            case "bind" -> {
                if (access.player()) {
                    bind(sender, args, access);
                } else {
                    usage(sender, access);
                }
            }
            default -> usage(sender, access);
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if ("sudo".equalsIgnoreCase(command.getName())) {
            return List.of();
        }
        return complete(accessOf(sender), args);
    }

    /** Pure tab-completion policy for /mcagent, given the sender's access and the typed arguments. */
    static List<String> complete(Access access, String[] args) {
        if (args.length == 0) {
            return topLevelSubcommands(access);
        }
        if (args.length == 1) {
            return matching(topLevelSubcommands(access), args[0]);
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "kb" -> {
                if (access.manage() && args.length == 2) {
                    return matching(KB_SUBCOMMANDS, args[1]);
                }
            }
            case "memory" -> {
                if (!access.manage()) {
                    return List.of();
                }
                if (args.length == 2) {
                    return matching(MEMORY_SUBCOMMANDS, args[1]);
                }
                if (args.length == 4 && args[1].equalsIgnoreCase("purge")) {
                    return matching(List.of("confirm"), args[3]);
                }
            }
            case "auth" -> {
                if (access.console() && args.length == 3) {
                    return matching(AUTH_ROLES, args[2]);
                }
            }
            default -> {
                return List.of();
            }
        }
        return List.of();
    }

    private static void sudo(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            send(sender, "[MCAgent] /sudo 只能由游戏内玩家执行");
            return;
        }
        String request = args.length == 0 ? "" : join(args, 0);
        String reason = MCAgentServer.requestGameSudo(player.getUniqueId(), player.getName(), request);
        if (args.length == 0) {
            reply(sender, reason == null ? "用法：/sudo <请求内容>" : reason);
            return;
        }
        if (reason != null) {
            reply(sender, reason);
        }
    }

    private static void usage(CommandSender sender, Access access) {
        StringBuilder text = new StringBuilder();
        if (access.player()) {
            text.append("/mcagent bind <回执号>");
        }
        if (access.manage()) {
            if (!text.isEmpty()) {
                text.append(" | ");
            }
            text.append("/mcagent status | reload | kb [list|reload|create <id> <名称>] | "
                    + "memory [list [关键词]|forget <id>|purge <玩家名|groupOpenId|memberOpenId> [confirm]|reload|clear-sessions]");
        }
        if (access.console()) {
            if (!text.isEmpty()) {
                text.append(" | ");
            }
            text.append("/mcagent auth <回执号> [owner|admin]");
        }
        if (text.isEmpty()) {
            text.append("没有可用子命令");
        }
        reply(sender, "用法：" + text);
    }

    private static void auth(CommandSender sender, String[] args, Access access) {
        if (args.length == 1) {
            reply(sender, "用法：/mcagent auth <回执号> [owner|admin]（仅服务端控制台/RCON）");
            return;
        }
        if (args.length > 3) {
            usage(sender, access);
            return;
        }
        MCAgentServer server = MCAgentServer.get();
        if (server == null) {
            send(sender, NOT_INITIALIZED);
            return;
        }
        QQAuthRole role = null;
        if (args.length == 3) {
            try {
                role = QQAuthRole.parseStrict(args[2]);
            } catch (IllegalArgumentException e) {
                send(sender, "[MCAgent] 角色只能是 owner 或 admin");
                return;
            }
        }
        MCAgentServer.AuthApprovalResult result = server.approveAuth(args[1], role);
        if (!result.ok()) {
            send(sender, "[MCAgent] " + result.message());
            return;
        }
        reply(sender, result.message());
    }

    private static void bind(CommandSender sender, String[] args, Access access) {
        if (args.length == 1) {
            reply(sender, "用法：/mcagent bind <回执号>（在游戏内由需要绑定的玩家本人执行，回执由 QQ 机器人给出）");
            return;
        }
        if (args.length != 2 || !(sender instanceof Player player)) {
            usage(sender, access);
            return;
        }
        MCAgentServer server = MCAgentServer.get();
        if (server == null) {
            send(sender, NOT_INITIALIZED);
            return;
        }
        MCAgentServer.BindResult result = server.bindQQ(args[1], player.getUniqueId(), player.getName());
        if (!result.ok()) {
            send(sender, "[MCAgent] " + result.message());
            return;
        }
        reply(sender, result.message());
    }

    private static void status(CommandSender sender) {
        MCAgentServer server = MCAgentServer.get();
        if (server == null) {
            send(sender, NOT_INITIALIZED);
            return;
        }
        reply(sender, server.statusText());
    }

    private static void reload(CommandSender sender) {
        if (MCAgentServer.get() == null) {
            send(sender, NOT_INITIALIZED);
            return;
        }
        MCAgentServer.requestReload();
        reply(sender, "已提交配置重载和网关重连，稍后用 /mcagent status 查看结果");
    }

    private static void kb(CommandSender sender, String[] args, Access access) {
        if (args.length == 1) {
            kbStatus(sender, false);
            return;
        }
        switch (args[1].toLowerCase(Locale.ROOT)) {
            case "list" -> {
                if (args.length == 2) {
                    kbStatus(sender, true);
                } else {
                    usage(sender, access);
                }
            }
            case "reload" -> {
                if (args.length == 2) {
                    kbReload(sender);
                } else {
                    usage(sender, access);
                }
            }
            case "create" -> {
                if (args.length >= 4) {
                    kbCreate(sender, args[2], join(args, 3));
                } else {
                    usage(sender, access);
                }
            }
            default -> usage(sender, access);
        }
    }

    private static void kbStatus(CommandSender sender, boolean detail) {
        MCAgentServer server = MCAgentServer.get();
        if (server == null) {
            send(sender, NOT_INITIALIZED);
            return;
        }
        reply(sender, server.knowledgeStatusText(detail));
    }

    private static void kbReload(CommandSender sender) {
        MCAgentServer server = MCAgentServer.get();
        if (server == null) {
            send(sender, NOT_INITIALIZED);
            return;
        }
        if (!server.requestKnowledgeReload()) {
            send(sender, "[MCAgent] 知识库未启用或 MCAgent 未运行，无法重载");
            return;
        }
        reply(sender, "已提交知识库重载（不重连 QQ 网关）；稍后用 /mcagent kb 查看结果");
    }

    private static void kbCreate(CommandSender sender, String id, String name) {
        MCAgentServer server = MCAgentServer.get();
        if (server == null) {
            send(sender, NOT_INITIALIZED);
            return;
        }
        KnowledgeBaseStore.CreateResult result = server.createKnowledgeBase(id, name);
        if (!result.ok()) {
            send(sender, "[MCAgent] " + result.message());
            return;
        }
        reply(sender, result.message() + "（知识库重载已提交；用 /mcagent kb list 查看）");
    }

    private static void memory(CommandSender sender, String[] args, Access access) {
        if (args.length == 1) {
            memoryStatus(sender);
            return;
        }
        switch (args[1].toLowerCase(Locale.ROOT)) {
            case "list" -> memoryList(sender, args.length >= 3 ? join(args, 2) : "");
            case "forget" -> {
                if (args.length == 3) {
                    memoryForget(sender, args[2]);
                } else {
                    usage(sender, access);
                }
            }
            case "purge" -> {
                if (args.length == 3) {
                    memoryPurge(sender, args[2], false);
                } else if (args.length == 4 && "confirm".equals(args[3])) {
                    memoryPurge(sender, args[2], true);
                } else {
                    usage(sender, access);
                }
            }
            case "reload" -> {
                if (args.length == 2) {
                    memoryReload(sender);
                } else {
                    usage(sender, access);
                }
            }
            case "clear-sessions" -> {
                if (args.length == 2) {
                    memoryClearSessions(sender);
                } else {
                    usage(sender, access);
                }
            }
            default -> usage(sender, access);
        }
    }

    private static void memoryStatus(CommandSender sender) {
        MCAgentServer server = MCAgentServer.get();
        if (server == null) {
            send(sender, NOT_INITIALIZED);
            return;
        }
        reply(sender, server.memoryStatusText(true));
    }

    private static void memoryList(CommandSender sender, String keyword) {
        MCAgentServer server = MCAgentServer.get();
        if (server == null) {
            send(sender, NOT_INITIALIZED);
            return;
        }
        reply(sender, server.memoryListText(keyword, 20));
    }

    private static void memoryForget(CommandSender sender, String id) {
        MCAgentServer server = MCAgentServer.get();
        if (server == null) {
            send(sender, NOT_INITIALIZED);
            return;
        }
        reply(sender, server.memoryForgetText(id));
    }

    private static void memoryPurge(CommandSender sender, String target, boolean confirm) {
        MCAgentServer server = MCAgentServer.get();
        if (server == null) {
            send(sender, NOT_INITIALIZED);
            return;
        }
        reply(sender, server.memoryPurgeText(target, confirm));
    }

    private static void memoryReload(CommandSender sender) {
        MCAgentServer server = MCAgentServer.get();
        if (server == null) {
            send(sender, NOT_INITIALIZED);
            return;
        }
        if (!server.requestMemoryReload()) {
            send(sender, "[MCAgent] 记忆未启用或 MCAgent 未运行，无法重载");
            return;
        }
        reply(sender, "已提交记忆重载（不重连 QQ 网关）；稍后用 /mcagent memory 查看结果");
    }

    private static void memoryClearSessions(CommandSender sender) {
        MCAgentServer server = MCAgentServer.get();
        if (server == null) {
            send(sender, NOT_INITIALIZED);
            return;
        }
        reply(sender, server.memoryClearSessionsText());
    }

    private static void reply(CommandSender sender, String text) {
        send(sender, "[MCAgent] " + text);
    }

    private static void send(CommandSender sender, String text) {
        sender.sendMessage(Component.text(text));
    }

    private static String join(String[] args, int from) {
        if (from >= args.length) {
            return "";
        }
        return String.join(" ", Arrays.copyOfRange(args, from, args.length)).trim();
    }

    private static List<String> matching(List<String> options, String prefix) {
        String lower = prefix == null ? "" : prefix.toLowerCase(Locale.ROOT);
        List<String> result = new ArrayList<>();
        for (String option : options) {
            if (option.startsWith(lower)) {
                result.add(option);
            }
        }
        return result;
    }
}
