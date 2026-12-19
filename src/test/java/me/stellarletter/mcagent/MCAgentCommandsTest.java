package me.stellarletter.mcagent;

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

class MCAgentCommandsTest {
    @BeforeAll
    static void bootstrapRegistries() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void consoleRequirementUsesFabricRecognizedPredicate() {
        // Fabric's command API rejects arbitrary lambda predicates. This guards
        // against regressing the auth subcommand back to a raw lambda.
        assertTrue(MCAgentCommands.CONSOLE_ONLY.getClass().getName()
                .endsWith("FabricPermissionCommandCheck"));
    }

    @Test
    void registersTheCommandTree() {
        CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
        MCAgentCommands.register(dispatcher);
        assertTrue(dispatcher.getRoot().getChild("mcagent") != null);
    }

    @Test
    void sudoCommandIsPlayerOnlyAndUsesASerializableArgument() {
        CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
        MCAgentCommands.register(dispatcher);
        CommandNode<CommandSourceStack> sudo = dispatcher.getRoot().getChild("sudo");
        assertTrue(sudo != null);
        assertTrue(sudo.getRequirement().getClass().getName().endsWith("FabricPermissionCommandCheck"));
        assertSerializableArgument(sudo.getChild("request"));
    }

    @Test
    void bindRequirementUsesFabricRecognizedPredicateAndSerializableArguments() {
        assertTrue(MCAgentCommands.PLAYER_ONLY.getClass().getName()
                .endsWith("FabricPermissionCommandCheck"));
        CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
        MCAgentCommands.register(dispatcher);
        CommandNode<CommandSourceStack> bind = dispatcher.getRoot()
                .getChild("mcagent").getChild("bind");
        assertTrue(bind != null);
        // The root node must stay open so ordinary players can reach /mcagent bind.
        assertTrue(dispatcher.getRoot().getChild("mcagent").getRequirement().test(null));
        assertSerializableArgument(bind.getChild("code"));
    }

    @Test
    void authArgumentsUseSerializableArgumentTypes() {
        CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
        MCAgentCommands.register(dispatcher);
        CommandNode<CommandSourceStack> code = dispatcher.getRoot()
                .getChild("mcagent").getChild("auth").getChild("code");
        CommandNode<CommandSourceStack> role = code.getChild("role");

        assertSerializableArgument(code);
        assertSerializableArgument(role);
    }

    @Test
    void knowledgeBaseCommandsAreRegisteredWithSerializableArguments() {
        CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
        MCAgentCommands.register(dispatcher);
        CommandNode<CommandSourceStack> kb = dispatcher.getRoot().getChild("mcagent").getChild("kb");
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

    @Test
    void memoryCommandsAreRegisteredWithSerializableArguments() {
        CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
        MCAgentCommands.register(dispatcher);
        CommandNode<CommandSourceStack> memory = dispatcher.getRoot().getChild("mcagent").getChild("memory");
        assertTrue(memory != null);
        assertTrue(memory.getChild("reload") != null);
        assertTrue(memory.getChild("clear-sessions") != null);

        CommandNode<CommandSourceStack> list = memory.getChild("list");
        assertTrue(list != null);
        assertSerializableArgument(list.getChild("keyword"));
        CommandNode<CommandSourceStack> forget = memory.getChild("forget");
        assertTrue(forget != null);
        assertSerializableArgument(forget.getChild("id"));
        CommandNode<CommandSourceStack> purge = memory.getChild("purge");
        assertTrue(purge != null);
        CommandNode<CommandSourceStack> target = purge.getChild("target");
        assertTrue(target != null);
        assertSerializableArgument(target);
        assertTrue(target.getChild("confirm") != null);
    }

    private static void assertSerializableArgument(CommandNode<CommandSourceStack> node) {
        if (!(node instanceof ArgumentCommandNode<?, ?> argumentNode)) {
            throw new AssertionError("expected an argument node: " + node.getName());
        }
        ArgumentType<?> type = argumentNode.getType();
        assertDoesNotThrow(() -> SerializableArgument.castOrThrow(type));
    }
}
