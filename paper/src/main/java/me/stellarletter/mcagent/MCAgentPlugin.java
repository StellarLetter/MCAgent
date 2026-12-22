package me.stellarletter.mcagent;

import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Paper entry point. Tool implementation for the Fabric mod of the same project:
 * the whole agent runtime is shared, only the platform hooks live here.
 */
public final class MCAgentPlugin extends JavaPlugin {
    @Override
    public void onEnable() {
        MCAgentCommands commands = new MCAgentCommands();
        PluginCommand mcagent = getCommand("mcagent");
        if (mcagent == null) {
            getLogger().severe("Command /mcagent is missing from plugin.yml; disabling MCAgent");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        mcagent.setExecutor(commands);
        mcagent.setTabCompleter(commands);
        PluginCommand sudo = getCommand("sudo");
        if (sudo == null) {
            // Another plugin may own the bare /sudo label; chat "@<bot> /sudo ..." still works.
            getLogger().warning("Command /sudo is not available for MCAgent; use '@<botName> /sudo ...' in chat instead");
        } else {
            sudo.setExecutor(commands);
        }
        getServer().getPluginManager().registerEvents(new GameChatListener(), this);
        MCAgentServer.bootstrap(this);
    }

    @Override
    public void onDisable() {
        MCAgentServer.stop();
    }
}
