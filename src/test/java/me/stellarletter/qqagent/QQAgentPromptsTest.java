package me.stellarletter.qqagent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class QQAgentPromptsTest {
    @TempDir
    Path tempDir;

    @Test
    void createsDefaultFilesAndReadsEditedPrompt() throws Exception {
        QQAgentPrompts.Content defaults = QQAgentPrompts.load(tempDir);

        assertTrue(Files.exists(tempDir.resolve("qqagent/system-prompt.txt")));
        assertTrue(Files.exists(tempDir.resolve("qqagent/user-message.txt")));
        assertTrue(defaults.systemPrompt().contains("execute_game_command"));
        assertTrue(defaults.systemPrompt().contains("request_qq_auth"));
        assertTrue(defaults.systemPrompt().contains("request_qq_bind"));
        assertTrue(defaults.systemPrompt().contains("/sudo"));
        assertTrue(defaults.systemPrompt().contains("workspace_list"));
        assertTrue(defaults.userMessageTemplate().contains("{message}"));

        Files.writeString(tempDir.resolve("qqagent/system-prompt.txt"), "custom system", StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("qqagent/user-message.txt"), "U:{nickname}:{message}", StandardCharsets.UTF_8);
        QQAgentPrompts.Content custom = QQAgentPrompts.load(tempDir);

        assertEquals("custom system", custom.systemPrompt());
        assertEquals("U:{nickname}:{message}", custom.userMessageTemplate());
    }

    @Test
    void rejectsMissingMessagePlaceholderAndEmptySystemPrompt() throws Exception {
        QQAgentPrompts.Content prompts = QQAgentPrompts.load(tempDir);
        Files.writeString(tempDir.resolve("qqagent/user-message.txt"), "no placeholder", StandardCharsets.UTF_8);
        assertThrows(IOException.class, () -> QQAgentPrompts.load(tempDir));

        Files.writeString(tempDir.resolve("qqagent/user-message.txt"), "{message}", StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("qqagent/system-prompt.txt"), "   ", StandardCharsets.UTF_8);
        assertThrows(IOException.class, () -> QQAgentPrompts.load(tempDir));

        Files.writeString(tempDir.resolve("qqagent/system-prompt.txt"), "ok", StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("qqagent/user-message.txt"), "{message}", StandardCharsets.UTF_8);
        assertEquals("ok", QQAgentPrompts.load(tempDir).systemPrompt());
    }

    @Test
    void userTemplateSubstitutionIsOnePass() {
        QQAgentPrompts.Content prompts = new QQAgentPrompts.Content("system", "U:{nickname}:{message}");

        assertEquals("U:{message}:hello", QQAgentPrompts.renderUserMessage(prompts, "{message}", "hello"));
        assertEquals("U:name:hi", QQAgentPrompts.renderUserMessage(prompts, "name", "hi"));
    }
}
