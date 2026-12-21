package org.jestron.roseac.violation;

import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.hover.content.Text;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.check.CheckConfig;
import org.jestron.roseac.check.CheckType;
import org.jestron.roseac.compat.ClientName;
import org.jestron.roseac.compat.Compat;
import org.jestron.roseac.data.PlayerData;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Yetkili bildirimleri: ayni isaretler toplanir, ustune gelince ayrinti gorunur. */
public final class Alerts {

    private final RoseAC plugin;
    private final Set<UUID> on = ConcurrentHashMap.newKeySet();
    private final Set<UUID> verbose = ConcurrentHashMap.newKeySet();

    public Alerts(RoseAC plugin) {
        this.plugin = plugin;
    }

    public void join(Player p) {
        if (plugin.settings().alertsOnJoin && p.hasPermission("roseac.bildirim")) {
            on.add(p.getUniqueId());
        }
    }

    public void quit(Player p) {
        on.remove(p.getUniqueId());
        verbose.remove(p.getUniqueId());
    }

    /** @return yeni durum */
    public boolean toggle(Player p) {
        if (on.remove(p.getUniqueId())) {
            return false;
        }
        on.add(p.getUniqueId());
        return true;
    }

    public boolean toggleVerbose(Player p) {
        if (verbose.remove(p.getUniqueId())) {
            return false;
        }
        verbose.add(p.getUniqueId());
        return true;
    }

    public static String number(double v) {
        return v >= 10 || v == Math.rint(v) ? String.valueOf(Math.round(v)) : String.format(Locale.ROOT, "%.1f", v);
    }

    void alert(PlayerData d, CheckType t, CheckConfig c, Violations.Record r) {
        int i = t.ordinal();
        long now = System.currentTimeMillis();
        if (!verbose.isEmpty()) {
            send(r, "", verbose, false);
        }
        if (r.vl < c.alertAt) {
            return;
        }
        d.muted[i]++;
        if (now - d.lastAlert[i] < plugin.settings().alertInterval) {
            return;
        }
        d.lastAlert[i] = now;
        String repeat = d.muted[i] > 1 ? plugin.messages().text("bildirim.tekrar", "adet", d.muted[i]) : "";
        d.muted[i] = 0;
        send(r, repeat, on, true);
        if (plugin.settings().alertConsole) {
            plugin.getLogger().info(ChatColor.stripColor(plugin.messages().text("bildirim.konsol", args(r, repeat))));
        }
        if (plugin.settings().discordAlerts && r.vl >= plugin.settings().discordMinVl) {
            plugin.discord().violation(r);
        }
    }

    private static Object[] args(Violations.Record r, String repeat) {
        return new Object[]{"oyuncu", r.player, "kontrol", r.check, "aciklama", r.description, "vl", number(r.vl), "sinir", number(r.limit),
                "tekrar", repeat, "detay", r.detail, "ping", r.ping, "tps", String.format(Locale.ROOT, "%.1f", r.tps),
                "surum", ClientName.of(r.protocol), "dunya", r.world, "x", r.x, "y", r.y, "z", r.z, "ceza", r.punishment};
    }

    private void send(Violations.Record r, String repeat, Set<UUID> to, boolean sound) {
        if (to.isEmpty()) {
            return;
        }
        Object[] args = args(r, repeat);
        TextComponent line = new TextComponent(TextComponent.fromLegacyText(plugin.messages().text("bildirim.mesaj", args)));
        List<String> hover = plugin.messages().lines("bildirim.ustune-gelince", args);
        BaseComponent[] info = TextComponent.fromLegacyText(String.join("\n", hover));
        line.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, new Text(info)));
        line.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/roseac git " + r.player));
        for (UUID id : to) {
            if (sound && verbose.contains(id)) {
                continue;
            }
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                p.spigot().sendMessage(line);
                if (sound) {
                    Compat.sound(p, plugin.settings().alertSound, 0.6f, 1.4f);
                }
            }
        }
    }

    public void broadcast(String message) {
        for (UUID id : on) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                p.sendMessage(message);
            }
        }
    }
}
