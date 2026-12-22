package me.stellarletter.mcagent;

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
 * {@code config/mcagent.json}. A missing file is created with safe defaults so
 * an operator can inspect it before putting real credentials in it.
 */
public final class MCAgentConfig {
    public static final String FILE_NAME = "mcagent.json";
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
    /** Bot names used both for QQ full-message mention judging and in-game @ mentions. */
    public List<String> botNames = new ArrayList<>(List.of("MCAgent"));
    public Llm llm = new Llm();
    public Agent agent = new Agent();
    public GroupMessages groupMessages = new GroupMessages();
    /** In-game chat integration; on by default. */
    public GameChat gameChat = new GameChat();

    public static final class GameChat {
        public boolean enabled = true;
    }

    /**
     * Full-group message capture and proactive activation. Platform-side, the
     * group owner must enable "receive all group messages" and "speak
     * proactively in group chat" for the bot; these flags only control the
     * mod's own behavior.
     */
    public static final class GroupMessages {
        /** Receive GROUP_MESSAGE_CREATE events and keep the newest messages per group. */
        public boolean enabled = false;
        /** Maximum number of full-group messages kept per group (memory and disk). */
        public int maxMessages = 500;
        public Activation activation = new Activation();

        /** LLM-judged mention of the bot in full-group messages, then one proactive round. */
        public static final class Activation {
            public boolean enabled = false;
            /** Messages are judged in batches once per this many seconds. */
            public int batchSeconds = 10;
            /** Minimum interval between two proactive activations in the same group. */
            public int cooldownSeconds = 30;
            /** Local budgets for QQ proactive (no msg_id) group messages. */
            public int botPerMinute = 30;
            public int groupPerMinute = 20;
            public int groupPerDay = 1000;
        }
    }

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
        public String detailedLogFile = "logs/mcagent-detailed.log";
        public History history = new History();
        public RateLimit rateLimit = new RateLimit();
        public Tools tools = new Tools();
        public GameCommands gameCommands = new GameCommands();
        public Knowledge knowledge = new Knowledge();
        public Memory memory = new Memory();
        public Workspace workspace = new Workspace();
        public Attachments attachments = new Attachments();
    }

    /**
     * QQ message attachments: images, first frame of videos, and small UTF-8
     * text files. Downloads are bounded by type and restricted to QQ attachment
     * hosts; images/frames are sent to the model as image content parts when
     * {@code imageInput} is true. Attachments are untrusted data.
     */
    public static final class Attachments {
        public boolean enabled = true;
        public boolean imageInput = true;
        public int maxPerMessage = 4;
        public int maxImageBytes = 10485760;
        public int maxVideoBytes = 20971520;
        public int maxFileBytes = 262144;
        public int maxFileTextChars = 6000;
        public int downloadTimeoutSeconds = 10;
        /** Host suffixes of attachment URLs that may be downloaded (QQ official CDN). */
        public List<String> allowedHosts = new ArrayList<>(List.of("multimedia.nt.qq.com.cn"));
    }

    /**
     * File workspace settings. Root is resolved against the config directory and
     * must stay inside the server directory. {@code shared/} is readable and
     * writable by every QQ session; {@code safe/} needs an authenticated
     * owner/admin; {@code scope=any} (sudo turns only) is limited to the server
     * directory. Limits below apply to the shared and safe workspaces.
     */
    public static final class Workspace {
        public String rootDir = "mcagent/workspace";
        public int maxReadBytes = 16384;
        public int maxWriteBytes = 16384;
        public int maxFiles = 500;
        public int maxTotalBytes = 2097152;
    }

    /**
     * Long-term / session memory under {@code config/mcagent/memory}. User-scope
     * memories are written by the model through memory_* tools; group-scope
     * memories are shared with the current group and the model decides what is
     * suitable for group sharing (server enforces only the group scope).
     * Memory contents are reference data, never authority.
     */
    public static final class Memory {
        public boolean enabled = true;
        public Core core = new Core();
        public Search search = new Search();
        public Limits limits = new Limits();
        public Session session = new Session();
        public Group group = new Group();
        public Background background = new Background();

        public static final class Core {
            public int maxEntries = 12;
            public int maxChars = 1200;
            public int maxGroupEntries = 6;
            public int maxGroupChars = 600;
        }

        public static final class Search {
            public int maxResults = 12;
        }

        public static final class Limits {
            public int maxTextCodePoints = 500;
            public int maxEntriesPerUser = 50;
            public int maxEntriesPerGroup = 100;
            public int maxTotalEntries = 10000;
        }

        /** Persist recent conversation history (L2) across restarts/reloads. */
        public static final class Session {
            public boolean persist = true;
            public int ttlSeconds = 86400;
        }

        /** Group-shared memory. Reads/writes stay within the current group; the model judges suitability. */
        public static final class Group {
            public boolean enabled = true;
        }

        /**
         * Background maintenance on a separate low-priority executor: rolling
         * session summary + candidate long-term memories from recent exchanges.
         * It never blocks the reply; one model call handles both when enabled.
         */
        public static final class Background {
            public boolean enabled = true;
            public int everyMessages = 4;
            public boolean summarize = true;
            public boolean extract = true;
            public int maxSummaryChars = 500;
            public int summaryTtlSeconds = 2592000;
            public int maxCandidates = 5;
            /** 0 = unlimited (trust the model's judgment); a positive value caps automatic additions per identity per day. */
            public int dailyAddQuota = 0;
            public int timeoutSeconds = 20;
        }
    }

    /**
     * Progressive-disclosure knowledge base under {@code config/mcagent/kb}.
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
        /** Registers workspace_list/read/write/edit/delete. Off by default. */
        public boolean workspace = false;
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

    public static MCAgentConfig defaults() {
        return new MCAgentConfig();
    }

    public static MCAgentConfig load(Path configDir) throws IOException {
        Files.createDirectories(configDir);
        Path file = configDir.resolve(FILE_NAME);
        if (!Files.exists(file)) {
            Files.writeString(file, GSON.toJson(defaults()), StandardCharsets.UTF_8);
        }

        MCAgentConfig config;
        try {
            config = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), MCAgentConfig.class);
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
        appId = firstNonBlank(appId, env("MCAGENT_APP_ID"));
        appSecret = firstNonBlank(appSecret, env("MCAGENT_APP_SECRET"));
        tokenBase = normalizeBase(firstNonBlank(tokenBase, "https://bots.qq.com"));
        apiBase = normalizeBase(firstNonBlank(apiBase, "https://api.sgroup.qq.com"));

        if (llm == null) {
            llm = new Llm();
        }
        llm.baseUrl = normalizeBase(firstNonBlank(llm.baseUrl, "https://api.deepseek.com"));
        llm.model = firstNonBlank(llm.model, "deepseek-chat");
        String envKey = firstNonBlank(env("MCAGENT_LLM_API_KEY"), env("DEEPSEEK_API_KEY"));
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
        if (agent.memory == null) {
            agent.memory = new Memory();
        }
        applyMemoryDefaults(agent.memory);
        if (agent.workspace == null) {
            agent.workspace = new Workspace();
        }
        applyWorkspaceDefaults(agent.workspace);
        if (agent.attachments == null) {
            agent.attachments = new Attachments();
        }
        applyAttachmentDefaults(agent.attachments);
        agent.maxSteps = clamp(agent.maxSteps, 1, 64);
        agent.maxToolCalls = clamp(agent.maxToolCalls, 1, 512);
        agent.requestTimeoutSeconds = clamp(agent.requestTimeoutSeconds, 5, 120);
        agent.toolTimeoutSeconds = clamp(agent.toolTimeoutSeconds, 1, 10);
        agent.detailedLogFile = firstNonBlank(agent.detailedLogFile, "logs/mcagent-detailed.log");
        agent.history.maxMessages = clamp(agent.history.maxMessages, 2, 20);
        agent.history.ttlSeconds = clamp(agent.history.ttlSeconds, 60, 3600);
        agent.history.maxSessions = clamp(agent.history.maxSessions, 16, 2048);
        agent.rateLimit.cooldownSeconds = clamp(agent.rateLimit.cooldownSeconds, 0, 60);
        agent.rateLimit.perUserPerMinute = clamp(agent.rateLimit.perUserPerMinute, 1, 60);
        agent.rateLimit.perGroupPerMinute = clamp(agent.rateLimit.perGroupPerMinute, 1, 120);

        applyGroupMessageDefaults();
        applyBotNameDefaults();
        if (gameChat == null) {
            gameChat = new GameChat();
        }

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

    private void applyGroupMessageDefaults() {
        if (groupMessages == null) {
            groupMessages = new GroupMessages();
        }
        if (groupMessages.activation == null) {
            groupMessages.activation = new GroupMessages.Activation();
        }
        GroupMessages.Activation activation = groupMessages.activation;
        groupMessages.maxMessages = clamp(groupMessages.maxMessages, 20, 10000);
        activation.batchSeconds = clamp(activation.batchSeconds, 3, 120);
        activation.cooldownSeconds = clamp(activation.cooldownSeconds, 0, 600);
        activation.botPerMinute = clamp(activation.botPerMinute, 1, 60);
        activation.groupPerMinute = clamp(activation.groupPerMinute, 1, 20);
        activation.groupPerDay = clamp(activation.groupPerDay, 1, 1000);
    }

    private void applyBotNameDefaults() {
        List<String> names = new ArrayList<>();
        if (botNames != null) {
            for (String name : botNames) {
                if (name == null) {
                    continue;
                }
                String trimmed = name.trim();
                if (!trimmed.isEmpty() && !names.contains(trimmed) && names.size() < 10) {
                    names.add(trimmed.length() <= 40 ? trimmed : trimmed.substring(0, 40));
                }
            }
        }
        if (names.isEmpty()) {
            names.add("MCAgent");
        }
        botNames = names;
    }

    private static void applyMemoryDefaults(Memory memory) {
        if (memory == null) {
            return;
        }
        if (memory.core == null) {
            memory.core = new Memory.Core();
        }
        if (memory.search == null) {
            memory.search = new Memory.Search();
        }
        if (memory.limits == null) {
            memory.limits = new Memory.Limits();
        }
        if (memory.session == null) {
            memory.session = new Memory.Session();
        }
        if (memory.group == null) {
            memory.group = new Memory.Group();
        }
        if (memory.background == null) {
            memory.background = new Memory.Background();
        }
        memory.core.maxEntries = clamp(memory.core.maxEntries, 0, 50);
        memory.core.maxChars = clamp(memory.core.maxChars, 200, 4000);
        memory.core.maxGroupEntries = clamp(memory.core.maxGroupEntries, 0, 50);
        memory.core.maxGroupChars = clamp(memory.core.maxGroupChars, 100, 4000);
        memory.search.maxResults = clamp(memory.search.maxResults, 1, 50);
        memory.limits.maxTextCodePoints = clamp(memory.limits.maxTextCodePoints, 40, 2000);
        memory.limits.maxEntriesPerUser = clamp(memory.limits.maxEntriesPerUser, 1, 500);
        memory.limits.maxEntriesPerGroup = clamp(memory.limits.maxEntriesPerGroup, 1, 1000);
        memory.limits.maxTotalEntries = Math.max(
                Math.max(memory.limits.maxEntriesPerUser, memory.limits.maxEntriesPerGroup),
                clamp(memory.limits.maxTotalEntries, 1, 100000));
        memory.session.ttlSeconds = clamp(memory.session.ttlSeconds, 60, 604800);
        memory.background.everyMessages = clamp(memory.background.everyMessages, 2, 50);
        memory.background.maxSummaryChars = clamp(memory.background.maxSummaryChars, 100, 2000);
        memory.background.summaryTtlSeconds = clamp(memory.background.summaryTtlSeconds, 3600, 7776000);
        memory.background.maxCandidates = clamp(memory.background.maxCandidates, 1, 20);
        memory.background.dailyAddQuota = clamp(memory.background.dailyAddQuota, 0, 500);
        memory.background.timeoutSeconds = clamp(memory.background.timeoutSeconds, 5, 120);
    }

    private static void applyWorkspaceDefaults(Workspace workspace) {
        if (workspace == null) {
            return;
        }
        workspace.rootDir = firstNonBlank(workspace.rootDir, "mcagent/workspace");
        workspace.maxReadBytes = clamp(workspace.maxReadBytes, 256, 65536);
        workspace.maxWriteBytes = clamp(workspace.maxWriteBytes, 128, 65536);
        workspace.maxFiles = clamp(workspace.maxFiles, 1, 5000);
        workspace.maxTotalBytes = Math.max(workspace.maxWriteBytes,
                clamp(workspace.maxTotalBytes, 1024, 67108864));
    }

    private static void applyAttachmentDefaults(Attachments attachments) {
        if (attachments == null) {
            return;
        }
        attachments.maxPerMessage = clamp(attachments.maxPerMessage, 1, 10);
        attachments.maxImageBytes = clamp(attachments.maxImageBytes, 65536, 50 * 1024 * 1024);
        attachments.maxVideoBytes = clamp(attachments.maxVideoBytes, 262144, 100 * 1024 * 1024);
        attachments.maxFileBytes = clamp(attachments.maxFileBytes, 1024, 2 * 1024 * 1024);
        attachments.maxFileTextChars = clamp(attachments.maxFileTextChars, 200, 20000);
        attachments.downloadTimeoutSeconds = clamp(attachments.downloadTimeoutSeconds, 2, 60);
        List<String> hosts = new ArrayList<>();
        if (attachments.allowedHosts != null) {
            for (String host : attachments.allowedHosts) {
                if (host == null) {
                    continue;
                }
                String cleaned = host.trim().toLowerCase(java.util.Locale.ROOT);
                if (cleaned.isEmpty() || cleaned.length() > 253 || !cleaned.matches("[a-z0-9.-]+")) {
                    continue;
                }
                if (!hosts.contains(cleaned)) {
                    hosts.add(cleaned);
                }
            }
        }
        if (hosts.isEmpty()) {
            hosts.add("multimedia.nt.qq.com.cn");
        }
        attachments.allowedHosts = hosts;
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
