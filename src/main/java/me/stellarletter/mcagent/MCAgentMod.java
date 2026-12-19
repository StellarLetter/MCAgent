package me.stellarletter.mcagent;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;

public final class MCAgentMod implements ModInitializer {
    public static final String MOD_ID = "mcagent";

    @Override
    public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(MCAgentServer::bootstrap);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> MCAgentServer.stop());
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                MCAgentCommands.register(dispatcher));
    }
}
