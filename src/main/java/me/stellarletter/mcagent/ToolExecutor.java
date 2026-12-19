package me.stellarletter.mcagent;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.server.MinecraftServer;

/**
 * Validates a model tool call and executes it on the Minecraft server thread.
 * The agent worker waits with a bounded timeout and turns every failure into a
 * small tool result for the model; it never touches game state itself.
 */
public final class ToolExecutor implements ToolInvoker {
    private static final Logger LOGGER = LoggerFactory.getLogger("MCAgent");

    private final ToolRegistry registry;
    private final MinecraftServer server;
    private final Executor serverExecutor;
    private final Duration timeout;

    public ToolExecutor(ToolRegistry registry, MinecraftServer server, Executor serverExecutor, Duration timeout) {
        this.registry = registry;
        this.server = server;
        this.serverExecutor = serverExecutor;
        this.timeout = timeout;
    }

    @Override
    public ToolResult execute(ToolCall call, AgentRequest request) {
        AgentTool tool = registry.find(call.name());
        if (tool == null) {
            DetailedLog.event("tool-reject", "tool=" + safeName(call.name()) + " error=unknown tool");
            return ToolResult.error("unknown tool: " + safeName(call.name()));
        }
        if (!tool.availableFor(request)) {
            DetailedLog.event("tool-reject", "tool=" + safeName(call.name())
                    + " error=tool not available in this round");
            return ToolResult.error("tool not available in this round: " + safeName(call.name()));
        }
        JsonObject args;
        try {
            args = parseArguments(call.argumentsJson());
        } catch (RuntimeException e) {
            DetailedLog.event("tool-reject", "tool=" + safeName(call.name()) + " error=arguments are not a JSON object");
            return ToolResult.error("arguments are not a JSON object");
        }
        String invalid = JsonSchemaValidator.validate(tool.spec().inputSchema(), args);
        if (invalid != null) {
            DetailedLog.event("tool-reject", "tool=" + safeName(call.name()) + " error=invalid arguments: " + invalid);
            return ToolResult.error("invalid arguments: " + invalid);
        }

        if (!tool.runsOnServerThread()) {
            return invokeDirect(tool, args, new ToolContext(server, request), call);
        }

        CompletableFuture<JsonObject> future = new CompletableFuture<>();
        try {
            serverExecutor.execute(() -> {
                try {
                    future.complete(tool.invoke(args, new ToolContext(server, request)));
                } catch (Throwable t) {
                    future.completeExceptionally(t);
                }
            });
        } catch (Throwable t) {
            return ToolResult.error("tool scheduler unavailable");
        }

        try {
            return ToolResult.ok(future.get(timeout.toMillis(), TimeUnit.MILLISECONDS));
        } catch (TimeoutException e) {
            future.cancel(false);
            DetailedLog.event("tool-error", "tool=" + call.name() + " error=timeout after " + timeout.toMillis() + "ms");
            return ToolResult.error("tool timed out after " + timeout.toMillis() + "ms");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            DetailedLog.event("tool-error", "tool=" + call.name() + " error=interrupted");
            return ToolResult.error("tool execution interrupted");
        } catch (ExecutionException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            LOGGER.warn("MCAgent tool {} failed: {}", call.name(), cause.toString());
            DetailedLog.event("tool-error", "tool=" + call.name() + " error=" + cause + "\n" + DetailedLog.stackTrace(cause));
            if (cause instanceof IllegalArgumentException) {
                return ToolResult.error("invalid arguments: " + cause.getMessage());
            }
            return ToolResult.error("tool execution failed");
        } catch (Exception e) {
            LOGGER.warn("MCAgent tool {} failed: {}", call.name(), e.toString());
            DetailedLog.event("tool-error", "tool=" + call.name() + " error=" + e + "\n" + DetailedLog.stackTrace(e));
            return ToolResult.error("tool execution failed");
        }
    }

    private static ToolResult invokeDirect(AgentTool tool, JsonObject args, ToolContext context, ToolCall call) {
        try {
            return ToolResult.ok(tool.invoke(args, context));
        } catch (IllegalArgumentException e) {
            DetailedLog.event("tool-error", "tool=" + call.name() + " error=" + e);
            return ToolResult.error("invalid arguments: " + e.getMessage());
        } catch (Throwable t) {
            LOGGER.warn("MCAgent tool {} failed: {}", call.name(), t.toString());
            DetailedLog.event("tool-error", "tool=" + call.name() + " error=" + t + "\n" + DetailedLog.stackTrace(t));
            return ToolResult.error("tool execution failed");
        }
    }

    private static JsonObject parseArguments(String raw) {
        if (raw == null || raw.isBlank()) {
            return new JsonObject();
        }
        JsonElement element = JsonParser.parseString(raw);
        if (!element.isJsonObject()) {
            throw new IllegalArgumentException("arguments must be an object");
        }
        return element.getAsJsonObject();
    }

    private static String safeName(String name) {
        if (name == null) {
            return "(null)";
        }
        return name.length() <= 64 ? name : name.substring(0, 64);
    }
}
