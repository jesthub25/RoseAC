package org.jestron.roseac.violation;

import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.hover.content.Text;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.check.CheckConfig;
import org.jestron.roseac.check.CheckType;
import org.jestron.roseac.compat.ClientName;
import org.jestron.roseac.compat.Compat;
import org.jestron.roseac.data.PlayerData;

import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Yetkili bildirimleri: ayni isaretler toplanir, ustune gelince ayrinti gorunur. */
public final class Alerts {

    private final RoseAC plugin;
    private final Set<UUID> on = ConcurrentHashMap.newKeySet();
    private final Set<UUID> verbose = ConcurrentHashMap.newKeySet();
    /** Ad -> son isaretin konumu: oyuncu ciktiktan sonra da bildirime tiklanabilsin. */
    private final Map<String, Location> places = Collections.synchronizedMap(new LinkedHashMap<String, Location>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Location> e) {
            return size() > 500;
        }
    });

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

    public boolean enabled(Player p) {
        return on.contains(p.getUniqueId());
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

    /** @return cikmis bir oyuncunun son isaretlendigi yer, bilinmiyorsa null */
    public Location lastPlace(String player) {
        Location l = places.get(player.toLowerCase(Locale.ROOT));
        return l == null ? null : l.clone();
    }

    void alert(PlayerData d, CheckType t, CheckConfig c, Violations.Record r) {
        String key = r.player.toLowerCase(Locale.ROOT);
        places.remove(key);
        places.put(key, r.place);
        int i = t.ordinal();
        long now = System.currentTimeMillis();
        if (!verbose.isEmpty()) {
            send(r, "", verbose, false);
        }
        if (r.vl < c.alertAt) {
            return;
        }
        d.muted[i]++;
        if (now - d.lastAlert[i] < plugin.checks().alertInterval) {
            return;
        }
        d.lastAlert[i] = now;
        int count = d.muted[i];
        String repeat = d.muted[i] > 1 ? plugin.messages().text("bildirim.tekrar", "adet", d.muted[i]) : "";
        d.muted[i] = 0;
        send(r, repeat, on, true);
        if (plugin.settings().alertConsole) {
            plugin.getLogger().info(ChatColor.stripColor(plugin.messages().text("bildirim.konsol", args(r, repeat))));
        }
        plugin.discord().violation(r, count);
    }

    private Object[] args(Violations.Record r, String repeat) {
        return new Object[]{"oyuncu", r.player, "kontrol", r.check, "aciklama", r.description, "vl", number(r.vl), "sinir", number(r.limit),
                "tekrar", repeat, "detay", r.detail, "ping", r.ping, "tps", String.format(Locale.ROOT, "%.1f", r.tps),
                "surum", ClientName.of(r.protocol), "dunya", r.world, "x", r.x, "y", r.y, "z", r.z, "ceza", r.punishment,
                "tam-x", exact(r.place.getX()), "tam-y", exact(r.place.getY()), "tam-z", exact(r.place.getZ()),
                "can", number(r.health), "mod", plugin.messages().text("oyun-modu." + r.mode.name().toLowerCase(Locale.ROOT)),
                "marka", r.brand, "toplam", r.flags, "saat", new SimpleDateFormat("HH:mm:ss").format(new Date(r.time))};
    }

    private static String exact(double v) {
        return String.format(Locale.ROOT, "%.1f", v);
    }

    /** Ustune gelince oyuncunun bilgileri gorunen, tiklayinca yanina goturen satir. */
    private TextComponent line(String text, Violations.Record r, Object[] args) {
        TextComponent line = new TextComponent(TextComponent.fromLegacyText(text));
        List<String> hover = plugin.messages().lines("bildirim.ustune-gelince", args);
        if (!hover.isEmpty()) {
            line.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, new Text(TextComponent.fromLegacyText(String.join("\n", hover)))));
        }
        line.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/roseac git " + r.player));
        return line;
    }

    private void send(Violations.Record r, String repeat, Set<UUID> to, boolean sound) {
        if (to.isEmpty()) {
            return;
        }
        Object[] args = args(r, repeat);
        TextComponent line = line(plugin.messages().text("bildirim.mesaj", args), r, args);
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

    /** Bildirimleri acik yetkililere ve konsola duz ileti. */
    public void staff(String message) {
        for (UUID id : on) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                p.sendMessage(message);
            }
        }
        plugin.getLogger().info(ChatColor.stripColor(message));
    }

    /** Tiklaninca kontrole alan oneri. */
    void suggest(String player, List<String> signs) {
        String text = plugin.messages().text("bildirim.oneri", "oyuncu", player, "adet", signs.size(), "belirtiler", String.join(", ", signs));
        TextComponent c = new TextComponent(TextComponent.fromLegacyText(text));
        c.setClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, "/kontrol " + player));
        c.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, new Text(TextComponent.fromLegacyText(plugin.messages().text("bildirim.oneri-tikla", "oyuncu", player)))));
        for (UUID id : on) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && p.hasPermission("roseac.kontrol")) {
                p.spigot().sendMessage(c);
            }
        }
        plugin.getLogger().info(ChatColor.stripColor(text));
    }

    void broadcast(String message, Violations.Record r) {
        TextComponent line = line(message, r, args(r, ""));
        for (UUID id : on) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                p.spigot().sendMessage(line);
            }
        }
    }
}
