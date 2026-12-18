package me.stellarletter.qqagent;

import java.time.Duration;
import java.util.List;

import com.google.gson.JsonObject;

/**
 * One chat-completion call. The caller owns the messages list and passes it
 * back unchanged except for appending the returned assistant/tool messages.
 */
@FunctionalInterface
public interface AgentModel {
    ModelTurn complete(List<JsonObject> messages, List<ToolSpec> tools, Duration timeout) throws Exception;
}
