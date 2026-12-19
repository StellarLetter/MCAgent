package me.stellarletter.mcagent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MCAgentPromptsTest {
    @TempDir
    Path tempDir;

    @Test
    void createsDefaultFilesAndReadsEditedPrompt() throws Exception {
        MCAgentPrompts.Content defaults = MCAgentPrompts.load(tempDir);

        assertTrue(Files.exists(tempDir.resolve("mcagent/system-prompt.txt")));
        assertTrue(Files.exists(tempDir.resolve("mcagent/user-message.txt")));
        assertTrue(defaults.systemPrompt().contains("execute_game_command"));
        assertTrue(defaults.systemPrompt().contains("request_qq_auth"));
        assertTrue(defaults.systemPrompt().contains("request_qq_bind"));
        assertTrue(defaults.systemPrompt().contains("/sudo"));
        assertTrue(defaults.systemPrompt().contains("workspace_list"));
        assertTrue(defaults.systemPrompt().contains("Markdown"));
        assertTrue(defaults.systemPrompt().contains("单独一行 --- 分隔"));
        assertTrue(defaults.userMessageTemplate().contains("{message}"));

        Files.writeString(tempDir.resolve("mcagent/system-prompt.txt"), "custom system", StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("mcagent/user-message.txt"), "U:{nickname}:{message}", StandardCharsets.UTF_8);
        MCAgentPrompts.Content custom = MCAgentPrompts.load(tempDir);

        assertEquals("custom system", custom.systemPrompt());
        assertEquals("U:{nickname}:{message}", custom.userMessageTemplate());
    }

    @Test
    void rejectsMissingMessagePlaceholderAndEmptySystemPrompt() throws Exception {
        MCAgentPrompts.Content prompts = MCAgentPrompts.load(tempDir);
        Files.writeString(tempDir.resolve("mcagent/user-message.txt"), "no placeholder", StandardCharsets.UTF_8);
        assertThrows(IOException.class, () -> MCAgentPrompts.load(tempDir));

        Files.writeString(tempDir.resolve("mcagent/user-message.txt"), "{message}", StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("mcagent/system-prompt.txt"), "   ", StandardCharsets.UTF_8);
        assertThrows(IOException.class, () -> MCAgentPrompts.load(tempDir));

        Files.writeString(tempDir.resolve("mcagent/system-prompt.txt"), "ok", StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("mcagent/user-message.txt"), "{message}", StandardCharsets.UTF_8);
        assertEquals("ok", MCAgentPrompts.load(tempDir).systemPrompt());
    }

    @Test
    void userTemplateSubstitutionIsOnePass() {
        MCAgentPrompts.Content prompts = new MCAgentPrompts.Content("system", "U:{nickname}:{message}");

        assertEquals("U:{message}:hello", MCAgentPrompts.renderUserMessage(prompts, "{message}", "hello"));
        assertEquals("U:name:hi", MCAgentPrompts.renderUserMessage(prompts, "name", "hi"));
    }
}
