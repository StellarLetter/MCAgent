package me.stellarletter.qqagent;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonSyntaxException;

/**
 * {@code config/qqagent.json}. A missing file is created with safe defaults so
 * an operator can inspect it before putting real credentials in it.
 */
public final class QQAgentConfig {
    public static final String FILE_NAME = "qqagent.json";
    private static final Gson GSON = new GsonBuilder()
            .setPrettyPrinting()
            .disableHtmlEscaping()
            .create();

    public boolean enabled = false;
    public String appId = "";
    public String appSecret = "";
    public String tokenBase = "https://bots.qq.com";
    public String apiBase = "https://api.sgroup.qq.com";
    /** Empty means "accept any group" (useful for first discovery); set this after validation. */
    public List<String> allowedGroupOpenIds = new ArrayList<>();
    public Llm llm = new Llm();
    public Agent agent = new Agent();

    public static final class Llm {
        public String baseUrl = "https://api.deepseek.com";
        public String apiKey = "";
        public String model = "deepseek-chat";
        public int timeoutSeconds = 20;
        /** Upper bound for max_tokens. Reasoning tokens (deepseek-flash etc.) also count against it. */
        public int maxOutputTokens = 2048;
        /** Send thinking={"type":"disabled"} (DeepSeek reasoning models). Off by default for other providers. */
        public boolean disableThinking = false;
        /**
         * Thinking strength for providers that accept OpenAI-style reasoning_effort.
         * Empty = do not send the field (provider default). Ignored when disableThinking=true.
         * Known values: none / minimal / low / medium / high / xhigh / ultra / max.
         */
        public String reasoningEffort = "";
        public int maxReplyCodePoints = 160;
        public int maxInputCodePoints = 1200;

        public String chatCompletionsUrl() {
            String base = baseUrl.trim();
            while (base.endsWith("/")) {
                base = base.substring(0, base.length() - 1);
            }
            if (base.endsWith("/chat/completions")) {
                return base;
            }
            return base + "/chat/completions";
        }
    }

    public static final class Agent {
        public int maxSteps = 4;
        public int maxToolCalls = 4;
        public int requestTimeoutSeconds = 30;
        public int toolTimeoutSeconds = 2;
        /** Write a separate detailed trace file (messages, prompts, model replies, tool results). */
        public boolean detailedLog = true;
        /** Detailed log path; relative paths are resolved against the server directory. */
        public String detailedLogFile = "logs/qqagent-detailed.log";
        public History history = new History();
        public RateLimit rateLimit = new RateLimit();
        public Tools tools = new Tools();
        public GameCommands gameCommands = new GameCommands();
        public Knowledge knowledge = new Knowledge();
    }

    /**
     * Progressive-disclosure knowledge base under {@code config/qqagent/kb}.
     * Editing files there and calling knowledge_list/read again (or the next QQ
     * message when autoReload=true) applies the new snapshot without a restart.
     */
    public static final class Knowledge {
        public boolean enabled = true;
        public boolean requireReadBeforeCommand = true;
        public boolean autoReload = true;
        public int maxEntryChars = 6000;
    }

    public static final class History {
        public boolean enabled = true;
        public int maxMessages = 8;
        public int ttlSeconds = 600;
        public int maxSessions = 256;
    }

    public static final class RateLimit {
        public int cooldownSeconds = 3;
        public int perUserPerMinute = 6;
        public int perGroupPerMinute = 12;
    }

    public static final class Tools {
        public boolean get_server_status = true;
        public boolean list_players = true;
        public boolean execute_game_command = false;
        public boolean request_qq_auth = true;
        public boolean request_qq_bind = true;
    }

    /**
     * Whitelist for execute_game_command. Every command template starts with a
     * fixed literal command name; the model may only choose an id and supply
     * validated placeholder values, never an arbitrary console command.
     */
    public static final class GameCommands {
        public List<GameCommand> commands = new ArrayList<>();
    }

    public static final class GameCommand {
        public String id = "";
        public String description = "";
        public String command = "";
        public Map<String, GameCommandArg> arguments = new LinkedHashMap<>();
    }

    public static final class GameCommandArg {
        public String description = "";
        public String type = "string";
        public int minLength = 0;
        public int maxLength = 200;
        public Double min;
        public Double max;
        public String pattern = "";
    }

    public static QQAgentConfig defaults() {
        return new QQAgentConfig();
    }

    public static QQAgentConfig load(Path configDir) throws IOException {
        Files.createDirectories(configDir);
        Path file = configDir.resolve(FILE_NAME);
        if (!Files.exists(file)) {
            Files.writeString(file, GSON.toJson(defaults()), StandardCharsets.UTF_8);
        }

        QQAgentConfig config;
        try {
            config = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), QQAgentConfig.class);
        } catch (JsonSyntaxException e) {
            throw new IOException("cannot parse " + file + ": " + e.getMessage(), e);
        }
        if (config == null) {
            config = defaults();
        }
        config.applyEnvironmentAndDefaults();
        return config;
    }

    /** Environment variables are an alternative to putting secrets in the server file. */
    private void applyEnvironmentAndDefaults() {
        appId = firstNonBlank(appId, env("QQAGENT_APP_ID"));
        appSecret = firstNonBlank(appSecret, env("QQAGENT_APP_SECRET"));
        tokenBase = normalizeBase(firstNonBlank(tokenBase, "https://bots.qq.com"));
        apiBase = normalizeBase(firstNonBlank(apiBase, "https://api.sgroup.qq.com"));

        if (llm == null) {
            llm = new Llm();
        }
        llm.baseUrl = normalizeBase(firstNonBlank(llm.baseUrl, "https://api.deepseek.com"));
        llm.model = firstNonBlank(llm.model, "deepseek-chat");
        String envKey = firstNonBlank(env("QQAGENT_LLM_API_KEY"), env("DEEPSEEK_API_KEY"));
        llm.apiKey = firstNonBlank(llm.apiKey, envKey);
        llm.timeoutSeconds = clamp(llm.timeoutSeconds, 5, 120);
        llm.maxOutputTokens = clamp(llm.maxOutputTokens, 64, 8192);
        llm.reasoningEffort = normalizeReasoningEffort(llm.reasoningEffort);
        llm.maxReplyCodePoints = clamp(llm.maxReplyCodePoints, 40, 1000);
        llm.maxInputCodePoints = clamp(llm.maxInputCodePoints, 100, 4000);

        if (agent == null) {
            agent = new Agent();
        }
        if (agent.history == null) {
            agent.history = new History();
        }
        if (agent.rateLimit == null) {
            agent.rateLimit = new RateLimit();
        }
        if (agent.tools == null) {
            agent.tools = new Tools();
        }
        if (agent.gameCommands == null) {
            agent.gameCommands = new GameCommands();
        }
        if (agent.gameCommands.commands == null) {
            agent.gameCommands.commands = new ArrayList<>();
        }
        if (agent.knowledge == null) {
            agent.knowledge = new Knowledge();
        }
        agent.knowledge.maxEntryChars = clamp(agent.knowledge.maxEntryChars, 500, 20000);
        agent.maxSteps = clamp(agent.maxSteps, 1, 8);
        agent.maxToolCalls = clamp(agent.maxToolCalls, 1, 8);
        agent.requestTimeoutSeconds = clamp(agent.requestTimeoutSeconds, 5, 120);
        agent.toolTimeoutSeconds = clamp(agent.toolTimeoutSeconds, 1, 10);
        agent.detailedLogFile = firstNonBlank(agent.detailedLogFile, "logs/qqagent-detailed.log");
        agent.history.maxMessages = clamp(agent.history.maxMessages, 2, 20);
        agent.history.ttlSeconds = clamp(agent.history.ttlSeconds, 60, 3600);
        agent.history.maxSessions = clamp(agent.history.maxSessions, 16, 2048);
        agent.rateLimit.cooldownSeconds = clamp(agent.rateLimit.cooldownSeconds, 0, 60);
        agent.rateLimit.perUserPerMinute = clamp(agent.rateLimit.perUserPerMinute, 1, 60);
        agent.rateLimit.perGroupPerMinute = clamp(agent.rateLimit.perGroupPerMinute, 1, 120);

        List<String> groups = new ArrayList<>();
        if (allowedGroupOpenIds != null) {
            for (String id : allowedGroupOpenIds) {
                if (id != null && !id.isBlank()) {
                    groups.add(id.trim());
                }
            }
        }
        allowedGroupOpenIds = groups.stream().distinct().toList();
    }

    private static final List<String> REASONING_EFFORTS = List.of(
            "none", "minimal", "low", "medium", "high", "xhigh", "ultra", "max");

    /** Trims and lowercases a reasoning_effort value; unknown values become "" (field not sent). */
    static String normalizeReasoningEffort(String value) {
        if (value == null) {
            return "";
        }
        String normalized = value.trim().toLowerCase(java.util.Locale.ROOT);
        return REASONING_EFFORTS.contains(normalized) ? normalized : "";
    }

    private static String normalizeBase(String value) {
        String result = value.trim();
        while (result.endsWith("/")) {
            result = result.substring(0, result.length() - 1);
        }
        return result;
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return "";
    }

    private static String env(String name) {
        return System.getenv(name);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
