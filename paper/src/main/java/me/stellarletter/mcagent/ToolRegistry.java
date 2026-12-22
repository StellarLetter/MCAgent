package me.stellarletter.mcagent;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Immutable-by-convention registry of tools available to this runtime. */
public final class ToolRegistry {
    private final Map<String, AgentTool> tools;

    public ToolRegistry(Collection<AgentTool> tools) {
        Map<String, AgentTool> map = new LinkedHashMap<>();
        for (AgentTool tool : tools) {
            String name = tool.spec().name();
            if (map.put(name, tool) != null) {
                throw new IllegalArgumentException("duplicate tool: " + name);
            }
        }
        this.tools = Collections.unmodifiableMap(map);
    }

    public AgentTool find(String name) {
        return tools.get(name);
    }

    public List<ToolSpec> specs() {
        List<ToolSpec> specs = new ArrayList<>(tools.size());
        for (AgentTool tool : tools.values()) {
            specs.add(tool.spec());
        }
        return List.copyOf(specs);
    }

    /** Specs visible to the model for one round (tools may be round-specific). */
    public List<ToolSpec> specs(AgentRequest request) {
        List<ToolSpec> specs = new ArrayList<>(tools.size());
        for (AgentTool tool : tools.values()) {
            if (tool.availableFor(request)) {
                specs.add(tool.spec());
            }
        }
        return List.copyOf(specs);
    }

    public List<String> names() {
        return List.copyOf(tools.keySet());
    }
}
