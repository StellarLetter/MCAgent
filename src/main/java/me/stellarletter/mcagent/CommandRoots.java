package me.stellarletter.mcagent;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * Maps command text to the command-root keys used by the knowledge base.
 *
 * <p>Commands are supplied in the same form a player types in chat. Vanilla
 * examples are {@code give @s stone} and {@code /give @s stone}; WorldEdit's
 * double-slash commands are written as {@code //set stone}. The Minecraft
 * server strips at most one leading slash before dispatch, so {@code //set}
 * dispatches to the literal {@code /set}. For the knowledge base we keep the
 * player-facing spelling ({@code give}, {@code //set}) as the key.
 */
final class CommandRoots {
    private CommandRoots() {
    }

    /** Normalizes one command token to its knowledge-base key. */
    static String normalizeToken(String token) {
        if (token == null) {
            return "";
        }
        String text = token.trim();
        if (text.isEmpty()) {
            return "";
        }
        if (text.startsWith("//")) {
            return text;
        }
        while (text.startsWith("/")) {
            text = text.substring(1);
        }
        int colon = text.indexOf(':');
        if (colon > 0) {
            text = text.substring(colon + 1);
        }
        return text.trim();
    }

    /**
     * Returns every command root that must have been read before the given
     * command may run: the command itself, plus the inner command of
     * {@code execute ... run ...} (and {@code return run ...} inside functions).
     */
    static List<String> requiredRoots(String command) {
        List<String> tokens = splitTopLevel(command);
        LinkedHashSet<String> roots = new LinkedHashSet<>();
        if (tokens.isEmpty()) {
            return List.of();
        }
        String first = normalizeToken(tokens.get(0));
        if (first.isEmpty()) {
            return List.of();
        }
        roots.add(first);
        if ("execute".equals(first) || "return".equals(first)) {
            int run = -1;
            for (int i = tokens.size() - 1; i >= 1; i--) {
                if ("run".equals(tokens.get(i))) {
                    run = i;
                    break;
                }
            }
            if (run >= 0 && run + 1 < tokens.size()) {
                String inner = normalizeToken(tokens.get(run + 1));
                if (!inner.isEmpty()) {
                    roots.add(inner);
                }
            }
        }
        return List.copyOf(roots);
    }

    /** Splits on whitespace outside quotes and NBT/selector brackets. */
    private static List<String> splitTopLevel(String text) {
        List<String> tokens = new ArrayList<>();
        if (text == null) {
            return tokens;
        }
        StringBuilder current = new StringBuilder();
        boolean quoted = false;
        boolean escaped = false;
        int depth = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (escaped) {
                current.append(c);
                escaped = false;
                continue;
            }
            if (c == '\\' && quoted) {
                current.append(c);
                escaped = true;
                continue;
            }
            if (c == '"') {
                quoted = !quoted;
                current.append(c);
                continue;
            }
            if (!quoted && (c == '{' || c == '[')) {
                depth++;
            } else if (!quoted && (c == '}' || c == ']')) {
                depth = Math.max(0, depth - 1);
            }
            if (Character.isWhitespace(c) && !quoted && depth == 0) {
                if (current.length() > 0) {
                    tokens.add(current.toString());
                    current.setLength(0);
                }
                continue;
            }
            current.append(c);
        }
        if (current.length() > 0) {
            tokens.add(current.toString());
        }
        return tokens;
    }
}
