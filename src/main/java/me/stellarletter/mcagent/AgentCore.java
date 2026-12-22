package me.stellarletter.mcagent;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.function.BiFunction;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Worker-side coordinator: cleans the input, runs the agent loop, and turns its
 * result into one or more QQ passive Markdown replies (the model decides the
 * message boundaries with a standalone {@code ---} line). It never touches the
 * Minecraft server thread; tools do that through ToolExecutor.
 */
public final class AgentCore {
    public static final String FALLBACK_REPLY = "助手暂时不可用，请稍后再试。";
    public static final String AUTH_FAILURE_REPLY = "助手配置有误，请联系服务器管理员。";
    /** A single user message can be answered with at most this many passive QQ replies. */
    public static final int MAX_PASSIVE_REPLIES = 5;
    private static final Logger LOGGER = LoggerFactory.getLogger("MCAgent");

    private final AgentLoop loop;
    private final ReplySender sender;
    private final int maxInputCodePoints;
    private final int maxReplyCodePoints;
    private final BiFunction<String, String, QQAuthRole> authRoles;
    private final BiFunction<String, String, List<QQBindStore.Binding>> bindings;
    private final AttachmentProcessor attachments;
    /** Directory holding the debug prompt files readable by the QQ {@code /prompt} command. */
    private volatile Path promptDir;
    private volatile boolean active = true;

    public AgentCore(AgentLoop loop, ReplySender sender, int maxInputCodePoints, int maxReplyCodePoints) {
        this(loop, sender, maxInputCodePoints, maxReplyCodePoints, (group, member) -> null);
    }

    public AgentCore(AgentLoop loop, ReplySender sender, int maxInputCodePoints, int maxReplyCodePoints,
                     BiFunction<String, String, QQAuthRole> authRoles) {
        this(loop, sender, maxInputCodePoints, maxReplyCodePoints, authRoles,
                (group, member) -> List.of());
    }

    public AgentCore(AgentLoop loop, ReplySender sender, int maxInputCodePoints, int maxReplyCodePoints,
                     BiFunction<String, String, QQAuthRole> authRoles,
                     BiFunction<String, String, List<QQBindStore.Binding>> bindings) {
        this(loop, sender, maxInputCodePoints, maxReplyCodePoints, authRoles, bindings, null);
    }

    public AgentCore(AgentLoop loop, ReplySender sender, int maxInputCodePoints, int maxReplyCodePoints,
                     BiFunction<String, String, QQAuthRole> authRoles,
                     BiFunction<String, String, List<QQBindStore.Binding>> bindings,
                     AttachmentProcessor attachments) {
        this.loop = loop;
        this.sender = sender;
        this.maxInputCodePoints = maxInputCodePoints;
        this.maxReplyCodePoints = maxReplyCodePoints;
        this.authRoles = authRoles;
        this.bindings = bindings == null ? (group, member) -> List.of() : bindings;
        this.attachments = attachments;
    }

    /** Enables the QQ-side {@code /prompt} debug command; without it the command is ignored. */
    public void setPromptDir(Path dataDir) {
        this.promptDir = dataDir;
    }

    /** Called when this runtime is being replaced by a reload or server shutdown. */
    public void close() {
        active = false;
    }

    public void handle(GroupAtMessage message) {
        if (!active) {
            return;
        }
        AttachmentProcessor.Prepared prepared = prepare(message);
        String input = prepared.text();
        QQAuthRole role = authRoles.apply(message.groupOpenId(), message.memberOpenId());
        DetailedLog.event("receive", "message=" + message.id()
                + " group=" + message.groupOpenId()
                + " member=" + message.memberOpenId()
                + " nickname=" + DetailedLog.clip(message.nickname(), 40)
                + " role=" + (role == null ? "none" : role.name())
                + " images=" + prepared.images().size()
                + " input=" + DetailedLog.clip(input, 2000));
        boolean sudo = false;
        if (hasSudoPrefix(input)) {
            if (role == null) {
                // Do not let an unauthenticated message reach the model with a sudo-looking prefix.
                boolean game = AgentRequest.GAME_GROUP_ID.equals(message.groupOpenId());
                DetailedLog.event("reject", "message=" + message.id()
                        + " unauthenticated /sudo" + (game ? " source=game" : ""));
                send(message, game
                        ? "你的游戏账号还没有绑定已认证的服主/管理员 QQ 账号，不能使用 /sudo。"
                        : "你的 QQ 账号还没有通过服务器控制台认证，不能使用 /sudo。");
                return;
            }
            String rest = input.substring(5).trim();
            if (rest.isEmpty()) {
                DetailedLog.event("reject", "message=" + message.id() + " empty /sudo request");
                send(message, "用法：/sudo <请求内容>");
                return;
            }
            input = rest;
            sudo = true;
        }
        String debugPrompt = null;
        String promptText = input;
        // QQ-side debug command only (in-game rounds never parse it); checked after /sudo so
        // the authentication decision above already applied.
        if (promptDir != null && !AgentRequest.GAME_GROUP_ID.equals(message.groupOpenId())
                && hasPromptPrefix(input)) {
            // Input is already cleaned (newlines collapsed), so the command is one line:
            // "/prompt <文件名> <消息正文>"; the file name ends at the first whitespace.
            String rest = input.substring(7).trim();
            int split = 0;
            while (split < rest.length() && !Character.isWhitespace(rest.charAt(split))) {
                split++;
            }
            String fileName = rest.substring(0, split);
            promptText = rest.substring(split).trim();
            if (fileName.isEmpty() || promptText.isEmpty() || fileName.indexOf('/') >= 0 || fileName.indexOf('\\') >= 0) {
                DetailedLog.event("reject", "message=" + message.id() + " /prompt usage");
                send(message, "用法：/prompt <文件名> <消息正文>（如 /prompt debug.txt 你好，文件名相对 config/mcagent/）");
                return;
            }
            try {
                debugPrompt = MCAgentPrompts.loadDebugPrompt(promptDir, fileName);
            } catch (IOException | RuntimeException e) {
                DetailedLog.event("reject", "message=" + message.id() + " /prompt file=" + DetailedLog.clip(fileName, 200)
                        + " error=" + e.getMessage());
                send(message, "无法读取提示词文件：" + e.getMessage());
                return;
            }
            input = promptText;
        }
        DetailedLog.event("request", "message=" + message.id() + " sudo=" + sudo
                + (debugPrompt != null ? " debugPrompt=true" : "") + " input=" + DetailedLog.clip(input, 2000));
        AgentRequest request = new AgentRequest(message.id(), message.groupOpenId(), message.memberOpenId(),
                message.nickname(), input, role, sudo, new RequestKnowledge(),
                bindings.apply(message.groupOpenId(), message.memberOpenId()), false, prepared.images());
        if (debugPrompt != null) {
            request = request.withPromptOverride(debugPrompt);
        }
        try {
            String reply = loop.run(request);
            if (!active) {
                return;
            }
            send(message, reply);
        } catch (Exception e) {
            if (!active) {
                return;
            }
            if (e instanceof LlmAuthException) {
                LOGGER.warn("MCAgent LLM 请求被拒绝，消息 {}: {}", message.id(), e.getMessage());
            } else {
                LOGGER.warn("MCAgent agent failed for message {}: {}", message.id(), e.toString(), e);
            }
            DetailedLog.event("error", "message=" + message.id() + " error=" + e
                    + "\n" + DetailedLog.stackTrace(e));
            send(message, e instanceof LlmAuthException ? AUTH_FAILURE_REPLY : FALLBACK_REPLY);
        }
    }

    /**
     * Runs one proactive activation round for a full-group message that an LLM
     * judged as mentioning the bot. There is no {@code /sudo} handling: the
     * sender did not address the bot through @, and a full message never grants
     * sudo. Nothing is sent unless the model calls {@code send_group_message};
     * the final text is internal and errors are not answered in the group.
     */
    public void handleProactive(GroupAtMessage message) {
        if (!active) {
            return;
        }
        AttachmentProcessor.Prepared prepared = prepare(message);
        String input = prepared.text();
        QQAuthRole role = authRoles.apply(message.groupOpenId(), message.memberOpenId());
        DetailedLog.event("proactive-activate", "message=" + message.id()
                + " group=" + message.groupOpenId()
                + " member=" + message.memberOpenId()
                + " nickname=" + DetailedLog.clip(message.nickname(), 40)
                + " role=" + (role == null ? "none" : role.name())
                + " images=" + prepared.images().size()
                + " input=" + DetailedLog.clip(input, 2000));
        AgentRequest request = AgentRequest.proactive(message, input, role,
                bindings.apply(message.groupOpenId(), message.memberOpenId()), prepared.images());
        try {
            String reply = loop.run(request);
            if (!active) {
                return;
            }
            DetailedLog.event("proactive-done", "message=" + message.id()
                    + " finalCodePoints=" + (reply == null ? 0 : reply.codePointCount(0, reply.length())));
        } catch (Exception e) {
            if (!active) {
                return;
            }
            if (e instanceof LlmAuthException) {
                LOGGER.warn("MCAgent LLM 请求被拒绝（主动轮），消息 {}: {}", message.id(), e.getMessage());
            } else {
                LOGGER.warn("MCAgent proactive agent failed for message {}: {}", message.id(), e.toString(), e);
            }
            DetailedLog.event("error", "message=" + message.id() + " proactive=true error=" + e
                    + "\n" + DetailedLog.stackTrace(e));
            // Deliberately no QQ fallback message in a proactive round.
        }
    }

    private AttachmentProcessor.Prepared prepare(GroupAtMessage message) {
        if (attachments != null) {
            return attachments.prepare(message, maxInputCodePoints);
        }
        return new AttachmentProcessor.Prepared(
                TextSanitizer.cleanInput(message.content(), maxInputCodePoints), List.of());
    }

    private static boolean hasSudoPrefix(String text) {
        return hasCommandPrefix(text, "/sudo");
    }

    private static boolean hasPromptPrefix(String text) {
        return hasCommandPrefix(text, "/prompt");
    }

    private static boolean hasCommandPrefix(String text, String command) {
        if (text.length() < command.length() || !text.regionMatches(true, 0, command, 0, command.length())) {
            return false;
        }
        return text.length() == command.length() || Character.isWhitespace(text.charAt(command.length()));
    }

    private void send(GroupAtMessage message, String raw) {
        if (!active) {
            return;
        }
        String safe = TextSanitizer.sanitizeReply(raw);
        if (safe.isBlank()) {
            safe = FALLBACK_REPLY;
        }
        List<String> parts = TextSanitizer.splitReply(safe, maxReplyCodePoints, MAX_PASSIVE_REPLIES);
        if (parts.isEmpty()) {
            // The reply contained only message separators; never stay silent on an @ message.
            safe = FALLBACK_REPLY;
            parts = TextSanitizer.splitReply(safe, maxReplyCodePoints, MAX_PASSIVE_REPLIES);
        }
        DetailedLog.event("reply", "message=" + message.id() + " sanitizedLength="
                + safe.codePointCount(0, safe.length()) + " parts=" + parts.size()
                + " maxPartCodePoints=" + maxReplyCodePoints + " text=" + DetailedLog.clip(safe, 4000));
        for (int i = 0; i < parts.size(); i++) {
            try {
                sender.sendGroupMessage(message.groupOpenId(), parts.get(i), message.id(), i + 1);
                DetailedLog.event("reply-sent", "message=" + message.id() + " seq=" + (i + 1) + "/" + parts.size()
                        + " length=" + parts.get(i).codePointCount(0, parts.get(i).length())
                        + " text=" + DetailedLog.clip(parts.get(i), 4000));
            } catch (Exception e) {
                // message.id() is not sensitive; keep the group openid out of ordinary logs.
                LOGGER.warn("MCAgent reply part {}/{} failed for message {}: {}",
                        i + 1, parts.size(), message.id(), e.toString());
                DetailedLog.event("reply-error", "message=" + message.id() + " seq=" + (i + 1) + "/" + parts.size()
                        + " error=" + e + "\n" + DetailedLog.stackTrace(e));
                break;
            }
        }
    }
}
