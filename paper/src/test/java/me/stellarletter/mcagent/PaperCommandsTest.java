package me.stellarletter.mcagent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

/**
 * Paper command/permission policy and plugin metadata. The Paper command layer
 * is a CommandExecutor + TabCompleter, so the access rules are kept in pure
 * helpers ({@link MCAgentCommands#topLevelSubcommands} and
 * {@link MCAgentCommands#complete}) and tested without a running server.
 */
class PaperCommandsTest {
    @Test
    void topLevelSubcommandsFollowConsolePlayerAndAdminAccess() {
        MCAgentCommands.Access console = new MCAgentCommands.Access(true, false, true);
        assertEquals(List.of("status", "reload", "kb", "memory", "auth"),
                MCAgentCommands.topLevelSubcommands(console));

        MCAgentCommands.Access adminPlayer = new MCAgentCommands.Access(false, true, true);
        assertEquals(List.of("status", "reload", "kb", "memory", "bind"),
                MCAgentCommands.topLevelSubcommands(adminPlayer));

        MCAgentCommands.Access player = new MCAgentCommands.Access(false, true, false);
        assertEquals(List.of("bind"), MCAgentCommands.topLevelSubcommands(player));

        MCAgentCommands.Access other = new MCAgentCommands.Access(false, false, false);
        assertTrue(MCAgentCommands.topLevelSubcommands(other).isEmpty());
    }

    @Test
    void completionUsesTheSameAccessRulesAndPrefixFiltering() {
        MCAgentCommands.Access console = new MCAgentCommands.Access(true, false, true);
        assertEquals(List.of("list", "reload", "create"),
                MCAgentCommands.complete(console, new String[]{"kb", ""}));
        assertEquals(List.of("reload"), MCAgentCommands.complete(console, new String[]{"re"}));
        assertEquals(List.of(), MCAgentCommands.complete(console, new String[]{"bind", ""}));
        assertEquals(List.of("owner", "admin"),
                MCAgentCommands.complete(console, new String[]{"auth", "code", ""}));
        assertEquals(List.of("auth"), MCAgentCommands.complete(console, new String[]{"auth"}));

        MCAgentCommands.Access player = new MCAgentCommands.Access(false, true, false);
        assertEquals(List.of("bind"), MCAgentCommands.complete(player, new String[]{"b"}));
        assertEquals(List.of(), MCAgentCommands.complete(player, new String[]{"auth", "code", ""}));
        assertEquals(List.of(), MCAgentCommands.complete(player, new String[]{"kb", ""}));

        MCAgentCommands.Access adminPlayer = new MCAgentCommands.Access(false, true, true);
        assertEquals(List.of("list", "forget", "purge", "reload", "clear-sessions"),
                MCAgentCommands.complete(adminPlayer, new String[]{"memory", ""}));
        assertEquals(List.of("confirm"),
                MCAgentCommands.complete(adminPlayer, new String[]{"memory", "purge", "player", ""}));
        assertEquals(List.of(), MCAgentCommands.complete(adminPlayer, new String[]{"memory", "purge", "player"}));
    }

    @Test
    void completionWithoutArgumentsListsPermittedRootSubcommands() {
        MCAgentCommands.Access adminPlayer = new MCAgentCommands.Access(false, true, true);
        assertEquals(MCAgentCommands.topLevelSubcommands(adminPlayer),
                MCAgentCommands.complete(adminPlayer, new String[0]));
    }

    @Test
    @SuppressWarnings("unchecked")
    void pluginYamlDeclaresCommandsPermissionAndApiVersion() throws Exception {
        Map<String, Object> yaml;
        try (InputStream in = getClass().getResourceAsStream("/plugin.yml")) {
            assertNotNull(in, "plugin.yml must be on the plugin classpath");
            yaml = (Map<String, Object>) new Yaml().load(in);
        }

        assertEquals("MCAgent", yaml.get("name"));
        assertEquals("0.16.1", String.valueOf(yaml.get("version")));
        assertEquals("me.stellarletter.mcagent.MCAgentPlugin", yaml.get("main"));
        // Paper 26.4.1 declares currentApiVersion 26.4.1; 26.4 is accepted by
        // its ApiVersion checker (not newer than current, not below minimum).
        assertEquals("26.4", String.valueOf(yaml.get("api-version")));

        Map<String, Object> commands = (Map<String, Object>) yaml.get("commands");
        assertTrue(commands.containsKey("mcagent"));
        assertTrue(commands.containsKey("sudo"));

        Map<String, Object> permissions = (Map<String, Object>) yaml.get("permissions");
        Map<String, Object> admin = (Map<String, Object>) permissions.get("mcagent.admin");
        assertEquals("op", admin.get("default"));
    }

    @Test
    void bundledResourcesAreOnThePaperClasspathButFabricMetadataIsNot() {
        assertNotNull(getClass().getResource("/mcagent/kb-defaults/manifest.txt"));
        assertNotNull(getClass().getResource("/mcagent/kb-defaults/mc-commands/list.md"));
        assertNotNull(getClass().getResource("/mcagent/kb-defaults/mc-common/base.json"));
        assertNotNull(getClass().getResource("/mcagent/kb-defaults/server/base.json"));
        assertNull(getClass().getResource("/fabric.mod.json"));
    }
}
