package me.stellarletter.qqagent;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.mojang.brigadier.CommandDispatcher;

import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.Bootstrap;

class QQAgentCommandsTest {
    @BeforeAll
    static void bootstrapRegistries() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void consoleRequirementUsesFabricRecognizedPredicate() {
        // Fabric's command API rejects arbitrary lambda predicates. This guards
        // against regressing the auth subcommand back to a raw lambda.
        assertTrue(QQAgentCommands.CONSOLE_ONLY.getClass().getName()
                .endsWith("FabricPermissionCommandCheck"));
    }

    @Test
    void registersTheCommandTree() {
        CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
        QQAgentCommands.register(dispatcher);
        assertTrue(dispatcher.getRoot().getChild("qqagent") != null);
    }
}
