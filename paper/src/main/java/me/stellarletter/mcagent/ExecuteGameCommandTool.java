package me.stellarletter.mcagent;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Constructor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Server;
import org.bukkit.command.CommandSender;

/**
 * Executes whitelisted commands by id normally. A console-authenticated QQ
 * user who explicitly used /sudo for this turn may instead supply a raw
 * command; that bypass is enforced from server-side request context, never
 * from the model's own claim.
 */
public final class ExecuteGameCommandTool implements AgentTool {
    private static final Logger LOGGER = LoggerFactory.getLogger("MCAgent");
    private static final int MAX_OUTPUT_CHARS = 4000;
    private static final AtomicBoolean CAPTURE_WARNING = new AtomicBoolean();

    private final GameCommandCatalog catalog;
    private final KnowledgeBaseStore knowledge;

    public ExecuteGameCommandTool(GameCommandCatalog catalog) {
        this(catalog, null);
    }

    public ExecuteGameCommandTool(GameCommandCatalog catalog, KnowledgeBaseStore knowledge) {
        this.catalog = catalog;
        this.knowledge = knowledge;
    }

    @Override
    public ToolSpec spec() {
        JsonObject schema = new JsonObject();
        schema.addProperty("type", "object");
        JsonObject properties = new JsonObject();

        JsonObject id = new JsonObject();
        id.addProperty("type", "string");
        id.addProperty("description", "配置白名单中的命令 id");
        JsonArray ids = new JsonArray();
        for (String commandId : catalog.ids()) {
            ids.add(commandId);
        }
        id.add("enum", ids);
        properties.add("id", id);

        JsonObject arguments = new JsonObject();
        arguments.addProperty("type", "object");
        arguments.addProperty("description", "按工具说明中该命令的 arguments 定义传入；无参数时省略或传 {}");
        properties.add("arguments", arguments);

        JsonObject command = new JsonObject();
        command.addProperty("type", "string");
        command.addProperty("description", "仅本轮系统备注明确写明 sudo 授权=已使用时可用：完整 Minecraft 命令文本（与游戏聊天输入一致，可带 / 前缀；WorldEdit 的 // 开头命令保留双斜杠）。与 id 二选一。");
        properties.add("command", command);

        schema.add("properties", properties);
        schema.addProperty("additionalProperties", false);

        String description = catalog.describeForModel()
                + "\n正常只填 id（白名单命令）。只有系统身份备注明确写明本轮 sudo 授权=已使用且发言者已认证时，"
                + "才能改用 command 字段提交完整白名单外命令；id 与 command 二选一。"
                + "\n服务端要求：执行任何指令（白名单或 sudo）前，本轮必须先调用 knowledge_read 读取 mc-commands 中该指令条目；"
                + "execute ... run ... 还要读取 run 后的内部指令条目，否则会被拒绝。";
        return new ToolSpec("execute_game_command", description, schema, false);
    }

    @Override
    public JsonObject invoke(JsonObject args, ToolContext context) {
        String id = GroupAtMessage.str(args, "id", "").trim();
        String rawCommand = GroupAtMessage.str(args, "command", "").trim();
        if (!id.isBlank() && !rawCommand.isBlank()) {
            throw new IllegalArgumentException("use either id or command, not both");
        }
        if (id.isBlank() && rawCommand.isBlank()) {
            throw new IllegalArgumentException("missing game command id or command");
        }

        String command;
        String mode;
        if (!rawCommand.isBlank()) {
            if (!context.request().sudo() || context.request().authRole() == null) {
                throw new IllegalArgumentException("raw command requires authenticated /sudo authorization");
            }
            if (args.has("arguments") && !args.get("arguments").isJsonNull()) {
                throw new IllegalArgumentException("command cannot be combined with arguments");
            }
            command = normalizeSudoCommand(rawCommand);
            mode = "sudo";
        } else {
            JsonObject arguments = new JsonObject();
            if (args.has("arguments") && !args.get("arguments").isJsonNull()) {
                if (!args.get("arguments").isJsonObject()) {
                    throw new IllegalArgumentException("arguments must be an object");
                }
                arguments = args.getAsJsonObject("arguments");
            }
            command = catalog.render(id, arguments);
            mode = "whitelist";
        }

        requireKnowledgeRead(command, context.request());

        MCAgentPlugin plugin = context.plugin();
        if (plugin == null) {
            throw new IllegalStateException("MCAgent plugin is not available");
        }
        Capture capture = new Capture(MAX_OUTPUT_CHARS);
        String failure = null;
        boolean dispatched = false;
        try {
            dispatched = dispatchWithCapture(plugin, command, capture);
        } catch (RuntimeException e) {
            failure = "command dispatch failed: " + e.getClass().getSimpleName();
            LOGGER.warn("MCAgent game command mode={} id={} from message {} failed: {}",
                    mode, id.isBlank() ? "-" : id, context.request().messageId(), e.toString());
        }

        JsonObject data = new JsonObject();
        data.addProperty("mode", mode);
        if (!id.isBlank()) {
            data.addProperty("command_id", id);
        }
        data.addProperty("success", failure == null && dispatched);
        data.addProperty("result", dispatched ? 1 : 0);
        data.addProperty("output", capture.text());
        if (failure != null) {
            data.addProperty("error", failure);
        }
        LOGGER.info("MCAgent executed game command mode={} id={} success={} (message {})",
                mode, id.isBlank() ? "-" : id, failure == null && dispatched,
                context.request().messageId());
        return data;
    }

    /**
     * Every command root used this turn must have a command entry read in this
     * request. execute/return wrappers additionally require the inner command's
     * entry. The knowledge base is the source of truth; a missing entry blocks
     * the command (add an entry and reload to allow it).
     */
    void requireKnowledgeRead(String command, AgentRequest request) {
        if (knowledge == null || !knowledge.requireReadBeforeCommand()) {
            return;
        }
        for (String root : CommandRoots.requiredRoots(command)) {
            if (request.knowledge().hasReadCommand(root)) {
                continue;
            }
            KnowledgeBaseStore.CommandMatch match = knowledge.commandMatch(root);
            if (match == null) {
                throw new IllegalArgumentException("指令 " + root
                        + " 在知识库 mc-commands 中缺少条目，不能执行；请管理员补充该指令条目并重载知识库");
            }
            throw new IllegalArgumentException("执行指令 " + root + " 前必须先调用 knowledge_read(kb=\""
                    + match.baseId() + "\", id=\"" + match.entryId() + "\") 读取该指令条目（本轮有效）");
        }
    }

    private static String normalizeSudoCommand(String raw) {
        String command = raw.trim();
        // WorldEdit double-slash commands ("//set") must keep both slashes:
        // the server strips exactly one slash before dispatching the literal.
        if (!command.startsWith("//")) {
            while (command.startsWith("/")) {
                command = command.substring(1).trim();
            }
        }
        if (command.isBlank()) {
            throw new IllegalArgumentException("sudo command is empty");
        }
        if (command.length() > 4000) {
            throw new IllegalArgumentException("sudo command too long");
        }
        if (command.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("sudo command contains control characters");
        }
        return command;
    }

    /**
     * Runs the command as a console-equivalent sender on the server thread. Paper's
     * {@code FeedbackForwardingSender} turns vanilla command feedback into Adventure
     * components, which we capture as plain text. It is a server-internal class, so
     * it is looked up reflectively; if a future Paper build drops it we fall back
     * to the real console (the command still runs, but its output is not captured).
     */
    private static boolean dispatchWithCapture(MCAgentPlugin plugin, String command, Capture capture) {
        Server server = plugin.getServer();
        CommandSender sender = forwardingSender(server, capture);
        if (sender == null) {
            if (CAPTURE_WARNING.compareAndSet(false, true)) {
                LOGGER.warn("MCAgent command output capture is unavailable on this Paper build; "
                        + "running commands as the console without captured output");
            }
            sender = server.getConsoleSender();
        }
        return server.dispatchCommand(sender, command);
    }

    private static CommandSender forwardingSender(Server server, Capture capture) {
        try {
            Class<?> type = Class.forName("io.papermc.paper.commands.FeedbackForwardingSender");
            for (Constructor<?> constructor : type.getConstructors()) {
                Class<?>[] parameters = constructor.getParameterTypes();
                if (parameters.length == 2
                        && parameters[0].isAssignableFrom(Consumer.class)
                        && parameters[1].isInstance(server)) {
                    Consumer<Component> feedback = component ->
                            capture.add(PlainTextComponentSerializer.plainText().serialize(component));
                    Object sender = constructor.newInstance(feedback, server);
                    if (sender instanceof CommandSender commandSender) {
                        return commandSender;
                    }
                }
            }
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            LOGGER.warn("MCAgent could not create Paper's feedback-forwarding command sender: {}", e.toString());
        }
        return null;
    }

    /** Bounded plain-text collector for command feedback. */
    private static final class Capture {
        private final StringBuilder output = new StringBuilder();
        private final int maxChars;
        private boolean truncated;

        private Capture(int maxChars) {
            this.maxChars = maxChars;
        }

        private void add(String line) {
            if (line == null || line.isEmpty()) {
                return;
            }
            if (output.length() >= maxChars) {
                truncated = true;
                return;
            }
            if (output.length() > 0) {
                output.append('\n');
            }
            int remaining = maxChars - output.length();
            if (line.length() <= remaining) {
                output.append(line);
            } else {
                output.append(line, 0, Math.max(0, remaining - 3)).append("...");
                truncated = true;
            }
        }

        private String text() {
            if (!truncated) {
                return output.toString();
            }
            return output + (output.length() > 0 ? "\n" : "") + "[output truncated]";
        }
    }
}
