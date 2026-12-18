package me.stellarletter.qqagent;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import net.minecraft.commands.CommandResultCallback;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;

/**
 * Executes only commands explicitly whitelisted in qqagent.json. The model
 * chooses a configured id and validated placeholder values; the command root
 * and literal structure come from the trusted config.
 */
public final class ExecuteGameCommandTool implements AgentTool {
    private static final Logger LOGGER = LoggerFactory.getLogger("QQAgent");
    private static final int MAX_OUTPUT_CHARS = 4000;

    private final GameCommandCatalog catalog;

    public ExecuteGameCommandTool(GameCommandCatalog catalog) {
        this.catalog = catalog;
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

        schema.add("properties", properties);
        JsonArray required = new JsonArray();
        required.add("id");
        schema.add("required", required);
        schema.addProperty("additionalProperties", false);

        return new ToolSpec("execute_game_command", catalog.describeForModel(), schema, false);
    }

    @Override
    public JsonObject invoke(JsonObject args, ToolContext context) {
        String id = GroupAtMessage.str(args, "id", "").trim();
        if (id.isBlank()) {
            throw new IllegalArgumentException("missing game command id");
        }
        JsonObject arguments = new JsonObject();
        if (args.has("arguments") && !args.get("arguments").isJsonNull()) {
            if (!args.get("arguments").isJsonObject()) {
                throw new IllegalArgumentException("arguments must be an object");
            }
            arguments = args.getAsJsonObject("arguments");
        }
        String command = catalog.render(id, arguments);

        MinecraftServer server = context.server();
        CommandSourceStack baseSource = server.createCommandSourceStack();
        if (baseSource == null) {
            throw new IllegalStateException("server has no command source (no respawn dimension?)");
        }
        CaptureSource capture = new CaptureSource(MAX_OUTPUT_CHARS);
        ResultCapture result = new ResultCapture();
        CommandSourceStack source = baseSource
                .withSource(capture)
                .withCallback(result);
        String failure = null;
        try {
            server.getCommands().performPrefixedCommand(source, command);
        } catch (RuntimeException e) {
            failure = "command dispatch failed: " + e.getClass().getSimpleName();
            LOGGER.warn("QQAgent game command id={} from message {} failed: {}", id, context.request().messageId(), e.toString());
        }

        JsonObject data = new JsonObject();
        data.addProperty("command_id", id);
        data.addProperty("success", failure == null && result.called && result.success);
        data.addProperty("result", result.called ? result.result : 0);
        data.addProperty("output", capture.text());
        if (failure != null) {
            data.addProperty("error", failure);
        }
        LOGGER.info("QQAgent executed game command id={} success={} (message {})",
                id, failure == null && result.called && result.success, context.request().messageId());
        return data;
    }

    private static final class ResultCapture implements CommandResultCallback {
        private boolean called;
        private boolean success;
        private int result;

        @Override
        public void onResult(boolean success, int result) {
            this.called = true;
            this.success = success;
            this.result = result;
        }
    }

    /** Captures source-bound feedback; broadcast effects still use Minecraft's normal mechanisms. */
    private static final class CaptureSource implements CommandSource {
        private final StringBuilder output = new StringBuilder();
        private final int maxChars;
        private boolean truncated;

        private CaptureSource(int maxChars) {
            this.maxChars = maxChars;
        }

        @Override
        public void sendSystemMessage(Component component) {
            if (component == null || output.length() >= maxChars) {
                truncated = true;
                return;
            }
            String line = component.getString();
            if (line.isEmpty()) {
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

        @Override
        public boolean acceptsSuccess() {
            return true;
        }

        @Override
        public boolean acceptsFailure() {
            return true;
        }

        @Override
        public boolean shouldInformAdmins() {
            return false;
        }

        private String text() {
            if (!truncated) {
                return output.toString();
            }
            return output + (output.length() > 0 ? "\n" : "") + "[output truncated]";
        }
    }
}
