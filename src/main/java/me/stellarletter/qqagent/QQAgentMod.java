package me.stellarletter.qqagent;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;

public final class QQAgentMod implements ModInitializer {
    public static final String MOD_ID = "qqagent";

    @Override
    public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(QQAgentServer::bootstrap);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> QQAgentServer.stop());
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                QQAgentCommands.register(dispatcher));
    }
}
