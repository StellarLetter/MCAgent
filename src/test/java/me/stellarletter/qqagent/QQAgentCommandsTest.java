package me.stellarletter.qqagent;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;

import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.SerializableArgument;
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

    @Test
    void bindRequirementUsesFabricRecognizedPredicateAndSerializableArguments() {
        assertTrue(QQAgentCommands.PLAYER_ONLY.getClass().getName()
                .endsWith("FabricPermissionCommandCheck"));
        CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
        QQAgentCommands.register(dispatcher);
        CommandNode<CommandSourceStack> bind = dispatcher.getRoot()
                .getChild("qqagent").getChild("bind");
        assertTrue(bind != null);
        // The root node must stay open so ordinary players can reach /qqagent bind.
        assertTrue(dispatcher.getRoot().getChild("qqagent").getRequirement().test(null));
        assertSerializableArgument(bind.getChild("code"));
    }

    @Test
    void authArgumentsUseSerializableArgumentTypes() {
        CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
        QQAgentCommands.register(dispatcher);
        CommandNode<CommandSourceStack> code = dispatcher.getRoot()
                .getChild("qqagent").getChild("auth").getChild("code");
        CommandNode<CommandSourceStack> role = code.getChild("role");

        assertSerializableArgument(code);
        assertSerializableArgument(role);
    }

    @Test
    void knowledgeBaseCommandsAreRegisteredWithSerializableArguments() {
        CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
        QQAgentCommands.register(dispatcher);
        CommandNode<CommandSourceStack> kb = dispatcher.getRoot().getChild("qqagent").getChild("kb");
        assertTrue(kb != null);
        assertTrue(kb.getChild("list") != null);
        assertTrue(kb.getChild("reload") != null);
        CommandNode<CommandSourceStack> create = kb.getChild("create");
        assertTrue(create != null);
        CommandNode<CommandSourceStack> id = create.getChild("id");
        CommandNode<CommandSourceStack> name = id.getChild("name");
        assertSerializableArgument(id);
        assertSerializableArgument(name);
    }

    private static void assertSerializableArgument(CommandNode<CommandSourceStack> node) {
        if (!(node instanceof ArgumentCommandNode<?, ?> argumentNode)) {
            throw new AssertionError("expected an argument node: " + node.getName());
        }
        ArgumentType<?> type = argumentNode.getType();
        assertDoesNotThrow(() -> SerializableArgument.castOrThrow(type));
    }
}
