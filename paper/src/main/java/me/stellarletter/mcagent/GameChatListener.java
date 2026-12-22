package me.stellarletter.mcagent;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

/**
 * Enqueues public player chat for MCAgent. The Paper chat event is usually
 * called off the main thread and must stay fast, so this only forwards the
 * original message text; mention detection, rate limiting and dispatch happen
 * on the MCAgent-GameChat thread.
 */
final class GameChatListener implements Listener {
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onAsyncChat(AsyncChatEvent event) {
        String content = PlainTextComponentSerializer.plainText().serialize(event.originalMessage());
        if (content.isBlank()) {
            return;
        }
        MCAgentServer.onGameChat(event.getPlayer().getUniqueId(), event.getPlayer().getName(), content);
    }
}
