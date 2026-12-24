package org.jestron.roseac.listener;

import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.server.ServerCommandEvent;
import org.bukkit.event.server.ServerListPingEvent;
import org.bukkit.event.server.ServerLoadEvent;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.config.Settings;

/** Sunucu olaylari: yasaklilar, bakim modu, Discord sohbeti ve OP bekcisi. */
public final class ServerListener implements Listener {

    private final RoseAC plugin;

    public ServerListener(RoseAC plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onLogin(AsyncPlayerPreLoginEvent e) {
        if (e.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED) {
            return;
        }
        String banned = plugin.bans().check(e.getUniqueId(), e.getName(), e.getAddress().getHostAddress(), plugin.gate().allowed(e.getUniqueId()));
        if (banned != null) {
            e.disallow(AsyncPlayerPreLoginEvent.Result.KICK_BANNED, banned);
            return;
        }
        String no = plugin.gate().check(e.getUniqueId());
        if (no != null) {
            e.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, no);
            return;
        }
        // En sona kalir: giremeyecek olan icin gunluk sorgu hakki harcanmaz
        String vpn = plugin.vpn().check(e.getUniqueId(), e.getName(), e.getAddress().getHostAddress(), plugin.gate().allowed(e.getUniqueId()));
        if (vpn != null) {
            e.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, vpn);
        }
    }

    /** Butun eklentiler acildi: ayni adli komutlar artik biliniyor. */
    @EventHandler
    public void onLoad(ServerLoadEvent e) {
        plugin.commands().settle(true);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPing(ServerListPingEvent e) {
        if (plugin.gate().closed()) {
            e.setMotd(plugin.messages().text("bakim.motd", "sebep", plugin.gate().reason()));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        plugin.gate().joined(e.getPlayer());
        plugin.vpn().joined(e.getPlayer());
        plugin.controls().join(e.getPlayer());
        plugin.reports().joined(e.getPlayer());
        if (shown(e.getJoinMessage())) {
            plugin.discord().system(e.getPlayer(), plugin.messages().plain(e.getPlayer().hasPlayedBefore() ? "sohbet.girdi" : "sohbet.ilk-giris", "oyuncu", e.getPlayer().getName()));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        if (shown(e.getQuitMessage())) {
            plugin.discord().system(e.getPlayer(), plugin.messages().plain("sohbet.cikti", "oyuncu", e.getPlayer().getName()));
        }
    }

    /** Gizlilik eklentileri giris/cikis iletisini siler; ayarla kapatilmissa da yazilmaz. */
    private boolean shown(String message) {
        Settings s = plugin.settings();
        return s.chatJoins && s.chatOut && message != null && !message.isEmpty();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent e) {
        Settings s = plugin.settings();
        String m = e.getDeathMessage();
        if (s.chatOut && s.chatDeaths && m != null && !m.isEmpty()) {
            plugin.discord().system(e.getEntity(), plugin.messages().plain("sohbet.oldu", "mesaj", ChatColor.stripColor(m)));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        Player p = e.getPlayer();
        plugin.opWatch().command(p.getName(), e.getMessage());
        plugin.controls().command(p, p.getName(), e.getMessage());
        plugin.vanish().talked(p, e.getMessage());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onConsole(ServerCommandEvent e) {
        String console = plugin.messages().plain("izleme.konsol");
        plugin.opWatch().command(console, e.getCommand());
        plugin.controls().command(e.getSender(), console, e.getCommand());
    }
}
