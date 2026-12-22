package me.stellarletter.mcagent;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Validated, immutable whitelist of server commands. The model can choose an
 * id and supply declared argument values; it can never supply the command
 * root or arbitrary command text.
 */
final class GameCommandCatalog {
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([A-Za-z_][A-Za-z0-9_]*)\\}");
    private static final Pattern ARG_NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");
    private static final Set<String> ARG_TYPES = Set.of("string", "integer", "number", "boolean");

    static final class Entry {
        final String id;
        final String description;
        final String template;
        final List<Arg> args;

        Entry(String id, String description, String template, List<Arg> args) {
            this.id = id;
            this.description = description;
            this.template = template;
            this.args = List.copyOf(args);
        }
    }

    static final class Arg {
        final String name;
        final String description;
        final String type;
        final int minLength;
        final int maxLength;
        final Double min;
        final Double max;
        final Pattern pattern;

        Arg(String name, MCAgentConfig.GameCommandArg config) {
            this.name = name;
            this.description = config.description == null ? "" : config.description.trim();
            this.type = config.type == null || config.type.isBlank() ? "string" : config.type.trim().toLowerCase();
            this.minLength = config.minLength;
            this.maxLength = config.maxLength;
            this.min = config.min;
            this.max = config.max;
            this.pattern = config.pattern == null || config.pattern.isBlank()
                    ? null : Pattern.compile(config.pattern);
        }

        String describe() {
            StringBuilder text = new StringBuilder(name);
            text.append("（").append(type);
            if ("string".equals(type)) {
                text.append("，长度 ").append(minLength).append("..").append(maxLength);
            } else if (("integer".equals(type) || "number".equals(type)) && (min != null || max != null)) {
                text.append("，范围 ")
                        .append(min == null ? "-∞" : min.toString())
                        .append("..")
                        .append(max == null ? "∞" : max.toString());
            }
            text.append("）");
            if (!description.isBlank()) {
                text.append("：").append(description);
            }
            return text.toString();
        }
    }

    private final Map<String, Entry> entries;

    GameCommandCatalog(MCAgentConfig.GameCommands config) {
        Map<String, Entry> map = new LinkedHashMap<>();
        if (config != null && config.commands != null) {
            if (config.commands.size() > 64) {
                throw new IllegalArgumentException("too many game commands (max 64)");
            }
            for (MCAgentConfig.GameCommand command : config.commands) {
                Entry entry = build(command);
                if (map.put(entry.id, entry) != null) {
                    throw new IllegalArgumentException("duplicate game command id: " + entry.id);
                }
            }
        }
        this.entries = Collections.unmodifiableMap(map);
    }

    boolean isEmpty() {
        return entries.isEmpty();
    }

    List<String> ids() {
        return List.copyOf(entries.keySet());
    }

    Entry entry(String id) {
        return entries.get(id);
    }

    String describeForModel() {
        StringBuilder text = new StringBuilder(
                "执行配置白名单内的 Minecraft 服务器指令（以服务端控制台权限执行）。id 必须从下列白名单中选择，arguments 必须按该命令的说明提供：");
        for (Entry entry : entries.values()) {
            text.append("\n- ").append(entry.id).append("：").append(entry.description);
            if (!entry.args.isEmpty()) {
                text.append("；arguments：");
                for (int i = 0; i < entry.args.size(); i++) {
                    if (i > 0) {
                        text.append("，");
                    }
                    text.append(entry.args.get(i).describe());
                }
            } else {
                text.append("；无参数");
            }
        }
        return text.toString();
    }

    /** Builds the final command from the fixed template and validated arguments. */
    String render(String id, JsonObject arguments) {
        Entry entry = id == null ? null : entries.get(id);
        if (entry == null) {
            throw new IllegalArgumentException("unknown game command id");
        }
        JsonObject provided = arguments == null ? new JsonObject() : arguments;
        for (String key : provided.keySet()) {
            if (entry.args.stream().noneMatch(arg -> arg.name.equals(key))) {
                throw new IllegalArgumentException("unexpected argument: " + key);
            }
        }

        Map<String, String> values = new LinkedHashMap<>();
        for (Arg arg : entry.args) {
            JsonElement value = provided.get(arg.name);
            if (value == null || value.isJsonNull()) {
                throw new IllegalArgumentException("missing argument: " + arg.name);
            }
            values.put(arg.name, validateAndFormat(arg, value));
        }

        Matcher matcher = PLACEHOLDER.matcher(entry.template);
        StringBuilder command = new StringBuilder();
        while (matcher.find()) {
            String name = matcher.group(1);
            String value = values.get(name);
            if (value == null) {
                throw new IllegalArgumentException("missing argument: " + name);
            }
            matcher.appendReplacement(command, Matcher.quoteReplacement(value));
        }
        matcher.appendTail(command);
        String result = command.toString().trim();
        if (result.isBlank()) {
            throw new IllegalArgumentException("command template produced an empty command");
        }
        if (result.length() > 4000) {
            throw new IllegalArgumentException("command too long");
        }
        return result;
    }

    private static Entry build(MCAgentConfig.GameCommand config) {
        if (config == null) {
            throw new IllegalArgumentException("null game command entry");
        }
        String id = config.id == null ? "" : config.id.trim();
        String description = config.description == null ? "" : config.description.trim();
        String template = config.command == null ? "" : config.command.trim();
        // Keep WorldEdit-style //commands intact; strip only ordinary leading slashes.
        if (!template.startsWith("//")) {
            while (template.startsWith("/")) {
                template = template.substring(1).trim();
            }
        }
        if (id.isBlank() || !ARG_NAME.matcher(id).matches()) {
            throw new IllegalArgumentException("game command id must match [A-Za-z_][A-Za-z0-9_]*");
        }
        if (description.isBlank()) {
            throw new IllegalArgumentException("game command " + id + " has no description");
        }
        if (template.isBlank()) {
            throw new IllegalArgumentException("game command " + id + " has no command");
        }
        if (template.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("game command " + id + " contains control characters");
        }
        int firstSpace = indexOfWhitespace(template);
        String root = firstSpace < 0 ? template : template.substring(0, firstSpace);
        if (PLACEHOLDER.matcher(root).find()) {
            throw new IllegalArgumentException("game command " + id + " must have a literal command root");
        }

        Map<String, MCAgentConfig.GameCommandArg> rawArgs = config.arguments == null
                ? Map.of() : config.arguments;
        Set<String> placeholders = new LinkedHashSet<>();
        Matcher matcher = PLACEHOLDER.matcher(template);
        while (matcher.find()) {
            placeholders.add(matcher.group(1));
        }
        for (String placeholder : placeholders) {
            if (!rawArgs.containsKey(placeholder)) {
                throw new IllegalArgumentException("game command " + id
                        + " has placeholder {" + placeholder + "} without an argument definition");
            }
        }
        for (String name : rawArgs.keySet()) {
            if (!placeholders.contains(name)) {
                throw new IllegalArgumentException("game command " + id
                        + " defines unused argument " + name);
            }
            if (!ARG_NAME.matcher(name).matches()) {
                throw new IllegalArgumentException("invalid argument name: " + name);
            }
        }

        List<Arg> args = new ArrayList<>();
        for (Map.Entry<String, MCAgentConfig.GameCommandArg> raw : rawArgs.entrySet()) {
            MCAgentConfig.GameCommandArg argConfig = raw.getValue();
            if (argConfig == null) {
                throw new IllegalArgumentException("null argument definition: " + raw.getKey());
            }
            Arg arg = new Arg(raw.getKey(), argConfig);
            if (!ARG_TYPES.contains(arg.type)) {
                throw new IllegalArgumentException("unsupported argument type: " + arg.type);
            }
            if (arg.minLength < 0 || arg.maxLength < arg.minLength) {
                throw new IllegalArgumentException("invalid string length range for " + arg.name);
            }
            if (arg.min != null && arg.max != null && arg.min > arg.max) {
                throw new IllegalArgumentException("invalid numeric range for " + arg.name);
            }
            args.add(arg);
        }
        return new Entry(id, description, template, args);
    }

    private static String validateAndFormat(Arg arg, JsonElement value) {
        switch (arg.type) {
            case "string": {
                if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
                    throw new IllegalArgumentException(arg.name + " must be a string");
                }
                String text = value.getAsString();
                int length = text.codePointCount(0, text.length());
                if (length < arg.minLength || length > arg.maxLength) {
                    throw new IllegalArgumentException(arg.name + " length is out of range");
                }
                if (text.chars().anyMatch(Character::isISOControl)
                        || text.indexOf('"') >= 0 || text.indexOf('\\') >= 0) {
                    throw new IllegalArgumentException(arg.name + " contains a forbidden character");
                }
                if (arg.pattern != null && !arg.pattern.matcher(text).matches()) {
                    throw new IllegalArgumentException(arg.name + " does not match the configured pattern");
                }
                return text;
            }
            case "integer": {
                long number = parseInteger(value, arg.name);
                checkRange(arg, number);
                return Long.toString(number);
            }
            case "number": {
                double number = parseNumber(value, arg.name);
                checkRange(arg, number);
                return Double.toString(number);
            }
            case "boolean": {
                if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean()) {
                    return Boolean.toString(value.getAsBoolean());
                }
                if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) {
                    String text = value.getAsString().trim().toLowerCase();
                    if ("true".equals(text) || "false".equals(text)) {
                        return text;
                    }
                }
                throw new IllegalArgumentException(arg.name + " must be a boolean");
            }
            default:
                throw new IllegalArgumentException("unsupported argument type: " + arg.type);
        }
    }

    private static long parseInteger(JsonElement value, String name) {
        try {
            if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()) {
                BigDecimal number = value.getAsBigDecimal();
                return number.longValueExact();
            }
            if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) {
                return Long.parseLong(value.getAsString().trim());
            }
        } catch (ArithmeticException | NumberFormatException e) {
            throw new IllegalArgumentException(name + " must be an integer");
        }
        throw new IllegalArgumentException(name + " must be an integer");
    }

    private static double parseNumber(JsonElement value, String name) {
        try {
            if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()) {
                double number = value.getAsDouble();
                if (Double.isFinite(number)) {
                    return number;
                }
            }
            if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) {
                double number = Double.parseDouble(value.getAsString().trim());
                if (Double.isFinite(number)) {
                    return number;
                }
            }
        } catch (NumberFormatException ignored) {
            // fall through to the same user-facing error
        }
        throw new IllegalArgumentException(name + " must be a number");
    }

    private static void checkRange(Arg arg, double value) {
        if ((arg.min != null && value < arg.min) || (arg.max != null && value > arg.max)) {
            throw new IllegalArgumentException(arg.name + " is out of range");
        }
    }

    private static int indexOfWhitespace(String text) {
        for (int i = 0; i < text.length(); i++) {
            if (Character.isWhitespace(text.charAt(i))) {
                return i;
            }
        }
        return -1;
    }
}
