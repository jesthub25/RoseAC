package org.jestron.roseac.server;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.compat.Compat;
import org.jestron.roseac.compat.Sched;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/** Yetkili sohbeti: /ys, isaretle yazma, acik mod, Discord kanali. /yetkililer de burada. */
public final class StaffChat implements Listener, TabExecutor {

    public static final String PERMISSION = "roseac.yetkilisohbet";
    private static final int MAX = 256;

    private final RoseAC plugin;
    /** Yazdigi her sey yetkili sohbetine gidenler. Cikinca silinmez: acik sanip herkese yazmasin. */
    private final Set<UUID> mode = ConcurrentHashMap.newKeySet();
    private boolean listening;

    public StaffChat(RoseAC plugin) {
        this.plugin = plugin;
        listen();
    }

    /** Ayara gore dinlenir; kapaliyken sohbete dokunulmaz. */
    public void listen() {
        boolean on = plugin.settings().staffChat;
        if (on && !listening) {
            Bukkit.getPluginManager().registerEvents(this, plugin);
        } else if (!on && listening) {
            HandlerList.unregisterAll(this);
            mode.clear();
        }
        listening = on;
    }

    // ------------------------------------------------------------------ sohbetten ayirma

    /** @return yetkili sohbetine gidecek metin; bu ileti oraya ait degilse null */
    static String pick(String mark, boolean mode, String text) {
        if (!mark.isEmpty() && text.startsWith(mark) && !text.substring(mark.length()).trim().isEmpty()) {
            return text.substring(mark.length()).trim();
        }
        return mode ? text : null;
    }

    private String pick(Player p, String text) {
        if (!plugin.settings().staffChat || !p.hasPermission(PERMISSION) || plugin.controls().of(p.getUniqueId()) != null) {
            return null;
        }
        return pick(plugin.settings().staffMark, mode.contains(p.getUniqueId()), text);
    }

    /** Hile kontrolu ve vanish bu iletiye karismasin. */
    public boolean claims(Player p, String text) {
        return pick(p, text) != null;
    }

    /** LOW: giris eklentileri sifresini yazmamis oyuncunun iletisini daha once iptal eder. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onChat(AsyncPlayerChatEvent e) {
        String text = pick(e.getPlayer(), e.getMessage());
        if (text != null) {
            e.setCancelled(true);
            say(e.getPlayer(), text);
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        if (!mode.contains(p.getUniqueId())) {
            return;
        }
        // Giris yazilarinin arasinda kaybolmasin
        Sched.later(plugin, () -> {
            if (p.isOnline() && mode.contains(p.getUniqueId()) && p.hasPermission(PERMISSION)) {
                plugin.messages().send(p, "yetkilisohbet.hala-acik");
            }
        }, 40);
    }

    // ------------------------------------------------------------------ gonderme

    static String clean(String text) {
        String s = ChatColor.stripColor(text).replaceAll("[\\p{Cntrl}\u00a7]+", " ").trim();
        return s.length() > MAX ? s.substring(0, MAX) : s;
    }

    /** Adi tek basina geciyor mu. */
    static boolean mentions(String text, String name) {
        return Pattern.compile("(?i)(?<![A-Za-z0-9_])" + Pattern.quote(name) + "(?![A-Za-z0-9_])").matcher(text).find();
    }

    private void say(CommandSender from, String raw) {
        String text = clean(raw);
        if (text.isEmpty()) {
            return;
        }
        Player p = from instanceof Player ? (Player) from : null;
        String name = p == null ? plugin.messages().plain("yetkilisohbet.konsol") : p.getName();
        deliver(p, "yetkilisohbet.oyun", name, text);
        plugin.discord().staff(p, name, text);
    }

    /** Discord'daki yetkili kanalindan. */
    public void fromDiscord(String name, String text) {
        if (plugin.settings().staffChat) {
            deliver(null, "yetkilisohbet.discord", name, text);
        }
    }

    private void deliver(Player from, String key, String name, String text) {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!p.hasPermission(PERMISSION)) {
                continue;
            }
            // Gizliligi, onu zaten gorebilenlere yazilir
            boolean hidden = from != null && plugin.vanish().is(from) && plugin.vanish().sees(p, from);
            p.sendMessage(plugin.messages().text(key, "gizli", hidden ? plugin.messages().text("yetkilisohbet.gizli") : "", "ad", name, "mesaj", text));
            if (!p.equals(from) && mentions(text, p.getName())) {
                Sched.player(plugin, p, () -> Compat.sound(p, "block.note_block.pling", 0.8f, 1.6f));
            }
        }
        if (plugin.settings().staffConsole) {
            plugin.getLogger().info(plugin.messages().plain(key, "gizli", "", "ad", name, "mesaj", text));
        }
    }

    // ------------------------------------------------------------------ komutlar

    @Override
    public boolean onCommand(CommandSender s, Command command, String label, String[] a) {
        if (!s.hasPermission(PERMISSION)) {
            plugin.messages().send(s, "komut.izin-yok");
        } else if (command.getName().equals("yetkililer")) {
            list(s);
        } else if (!plugin.settings().staffChat) {
            plugin.messages().send(s, "yetkilisohbet.kapali");
        } else if (a.length > 0) {
            say(s, String.join(" ", a));
        } else if (s instanceof Player) {
            UUID id = ((Player) s).getUniqueId();
            boolean on = mode.add(id);
            if (!on) {
                mode.remove(id);
            }
            plugin.messages().send(s, on ? "yetkilisohbet.acildi" : "yetkilisohbet.kapandi");
            if (on && !plugin.settings().staffMark.isEmpty()) {
                plugin.messages().send(s, "yetkilisohbet.ipucu", "isaret", plugin.settings().staffMark);
            }
        } else {
            plugin.messages().send(s, "komut.kullanim", "kullanim", "/ys <mesaj>");
        }
        return true;
    }

    private void list(CommandSender s) {
        List<String> out = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.hasPermission(PERMISSION) && plugin.vanish().sees(s, p)) {
                out.add(p.getName() + (plugin.vanish().is(p) ? " " + plugin.messages().text("yetkilisohbet.gizli").trim() : ""));
            }
        }
        out.sort(String.CASE_INSENSITIVE_ORDER);
        plugin.messages().send(s, out.isEmpty() ? "yetkilisohbet.yetkili-yok" : "yetkilisohbet.yetkililer", "adet", out.size(),
                "oyuncular", String.join(plugin.messages().text("yetkilisohbet.ayrac"), out));
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command command, String label, String[] a) {
        List<String> out = new ArrayList<>();
        if (a.length > 0 && !command.getName().equals("yetkililer") && s.hasPermission(PERMISSION)) {
            String start = a[a.length - 1].toLowerCase(Locale.ROOT);
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.getName().toLowerCase(Locale.ROOT).startsWith(start) && plugin.vanish().sees(s, p)) {
                    out.add(p.getName());
                }
            }
        }
        return out;
    }
}
