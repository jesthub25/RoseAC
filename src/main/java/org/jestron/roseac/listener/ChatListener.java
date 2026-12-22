package org.jestron.roseac.listener;

import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.jestron.roseac.RoseAC;

/** Yalnizca sohbet koprusu acikken kaydedilir: kapaliyken sohbete hic dokunulmaz. */
public final class ChatListener implements Listener {

    private final RoseAC plugin;

    public ChatListener(RoseAC plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChat(AsyncPlayerChatEvent e) {
        plugin.discord().chat(e.getPlayer(), e.getMessage());
    }
}
