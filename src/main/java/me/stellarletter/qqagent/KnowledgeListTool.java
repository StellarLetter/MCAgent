package me.stellarletter.qqagent;

import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/**
 * Progressive-disclosure level 1: list knowledge bases, list one base's
 * entries, or search entry metadata. Entry bodies are only returned by
 * KnowledgeReadTool.
 */
public final class KnowledgeListTool implements AgentTool {
    private final KnowledgeBaseStore store;

    public KnowledgeListTool(KnowledgeBaseStore store) {
        this.store = store;
    }

    @Override
    public ToolSpec spec() {
        JsonObject schema = new JsonObject();
        schema.addProperty("type", "object");
        JsonObject properties = new JsonObject();

        JsonObject kb = new JsonObject();
        kb.addProperty("type", "string");
        kb.addProperty("description", "知识库 id；省略时列出所有知识库（若给了 query 则在所有知识库中搜索）");
        properties.add("kb", kb);

        JsonObject query = new JsonObject();
        query.addProperty("type", "string");
        query.addProperty("description", "可选关键词，在条目 id/标题/摘要/标签/指令名中搜索（所有词都要命中）");
        properties.add("query", query);

        JsonObject limit = new JsonObject();
        limit.addProperty("type", "integer");
        limit.addProperty("description", "最多返回多少条，默认 40，最大 200");
        properties.add("limit", limit);

        schema.add("properties", properties);
        schema.addProperty("additionalProperties", false);
        return new ToolSpec("knowledge_list",
                "列出知识库（不带 kb 和 query）、列出某个知识库的条目（带 kb），或按关键词搜索条目（带 query）。"
                        + "这是渐进式披露的第一层，只返回 id、标题、摘要等目录信息；确定条目后用 knowledge_read 读取全文。"
                        + "回答 Minecraft 常识、本服玩法/规则、指令用法前先调用本工具定位条目。",
                schema, true);
    }

    @Override
    public JsonObject invoke(JsonObject args, ToolContext context) {
        String kb = GroupAtMessage.str(args, "kb", "").trim();
        String query = GroupAtMessage.str(args, "query", "").trim();
        int limit = 40;
        if (args.has("limit") && args.get("limit").isJsonPrimitive()) {
            try {
                limit = args.get("limit").getAsInt();
            } catch (RuntimeException ignored) {
                // Schema validation normally catches this; keep a safe default.
            }
        }
        limit = Math.max(1, Math.min(200, limit));

        JsonObject data = new JsonObject();
        if (!query.isEmpty()) {
            if (!kb.isEmpty() && store.base(kb) == null) {
                throw new IllegalArgumentException("unknown knowledge base: " + kb + " (" + availableBases() + ")");
            }
            List<KnowledgeBaseStore.Hit> hits = store.search(kb.isEmpty() ? null : kb, query, limit);
            JsonArray entries = new JsonArray();
            for (KnowledgeBaseStore.Hit hit : hits) {
                JsonObject item = new JsonObject();
                item.addProperty("kb", hit.baseId());
                item.addProperty("kb_name", hit.baseName());
                item.addProperty("id", hit.entryId());
                item.addProperty("title", hit.title());
                item.addProperty("summary", hit.summary());
                addStringArray(item, "tags", hit.tags());
                if (hit.commandDisplay() != null && !hit.commandDisplay().isBlank()) {
                    item.addProperty("commands", hit.commandDisplay());
                }
                entries.add(item);
            }
            data.addProperty("query", query);
            if (!kb.isEmpty()) {
                data.addProperty("kb", kb);
            }
            data.addProperty("returned", entries.size());
            data.addProperty("limit", limit);
            data.add("entries", entries);
            data.addProperty("hint", "条目正文请用 knowledge_read(kb, id) 读取。");
            return data;
        }

        if (!kb.isEmpty()) {
            KnowledgeBaseStore.Base base = store.base(kb);
            if (base == null) {
                throw new IllegalArgumentException("unknown knowledge base: " + kb + " (" + availableBases() + ")");
            }
            JsonObject summary = new JsonObject();
            summary.addProperty("id", base.id());
            summary.addProperty("name", base.name());
            summary.addProperty("description", base.description());
            summary.addProperty("role", base.role().name().toLowerCase());
            summary.addProperty("entry_count", base.entries().size());
            data.add("kb", summary);
            JsonArray entries = new JsonArray();
            for (KnowledgeBaseStore.Entry entry : base.entries()) {
                if (entries.size() >= limit) {
                    break;
                }
                JsonObject item = new JsonObject();
                item.addProperty("id", entry.id());
                item.addProperty("title", entry.title());
                item.addProperty("summary", entry.summary());
                addStringArray(item, "tags", entry.tags());
                if (!entry.commands().isEmpty()) {
                    item.addProperty("commands", entry.commandDisplay());
                }
                entries.add(item);
            }
            data.addProperty("total", base.entries().size());
            data.addProperty("returned", entries.size());
            data.addProperty("limit", limit);
            data.addProperty("truncated", base.entries().size() > entries.size());
            data.add("entries", entries);
            data.addProperty("hint", "条目正文请用 knowledge_read(kb, id) 读取。");
            return data;
        }

        JsonArray bases = new JsonArray();
        for (KnowledgeBaseStore.Base base : store.bases()) {
            JsonObject item = new JsonObject();
            item.addProperty("id", base.id());
            item.addProperty("name", base.name());
            item.addProperty("description", base.description());
            item.addProperty("role", base.role().name().toLowerCase());
            item.addProperty("entry_count", base.entries().size());
            bases.add(item);
        }
        data.addProperty("returned", bases.size());
        data.add("bases", bases);
        data.addProperty("hint", store.bases().isEmpty()
                ? "当前没有可用知识库。"
                : "用 knowledge_list(kb=\"...\") 查看某知识库的条目，或 knowledge_list(query=\"...\") 搜索。");
        return data;
    }

    private String availableBases() {
        List<KnowledgeBaseStore.Base> bases = store.bases();
        if (bases.isEmpty()) {
            return "no knowledge bases loaded";
        }
        StringBuilder text = new StringBuilder("available: ");
        for (int i = 0; i < bases.size(); i++) {
            if (i > 0) {
                text.append(", ");
            }
            text.append(bases.get(i).id());
        }
        return text.toString();
    }

    private static void addStringArray(JsonObject target, String key, List<String> values) {
        JsonArray array = new JsonArray();
        for (String value : values) {
            array.add(value);
        }
        target.add(key, array);
    }
}
