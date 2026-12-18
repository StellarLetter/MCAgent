package com.cosmos.qqagent;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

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

    public static final class Llm {
        public String baseUrl = "https://api.deepseek.com";
        public String apiKey = "";
        public String model = "deepseek-chat";
        public int timeoutSeconds = 20;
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
        llm.maxReplyCodePoints = clamp(llm.maxReplyCodePoints, 40, 1000);
        llm.maxInputCodePoints = clamp(llm.maxInputCodePoints, 100, 4000);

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
