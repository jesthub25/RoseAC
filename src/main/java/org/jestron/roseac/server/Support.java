package org.jestron.roseac.server;

import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.hover.content.Text;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.compat.Compat;
import org.jestron.roseac.compat.Sched;
import org.jestron.roseac.config.TicketRules.Topic;
import org.jestron.roseac.violation.Staff;
import org.jestron.roseac.violation.Tickets.Ticket;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Destek taleplerinin oyundaki tarafi: sohbetten yazma, haberler, ad dogrulama. Kanallar Discord'dadir. */
public final class Support implements Listener {

    public static final String PERMISSION = "roseac.destek";
    public static final String STAFF = "roseac.destek.yetkili";
    private static final long PATIENCE = 180_000L;
    private static final int KEPT = 8;

    /** Oyuncunun sohbete yazmasi beklenen sey. */
    private static final class Draft {
        Topic topic;
        String target = "";
        Ticket reply;
        long until;
    }

    private final RoseAC plugin;
    private final Map<UUID, Draft> drafts = new ConcurrentHashMap<>();
    private final Map<UUID, Long> spoke = new ConcurrentHashMap<>();

    public Support(RoseAC plugin) {
        this.plugin = plugin;
    }

    // ------------------------------------------------------------------ kim neyi gorur

    public String topic(Ticket t) {
        Topic x = plugin.ticketRules().topics.get(t.topic);
        return x == null || x.name.isEmpty() ? t.topic : x.name;
    }

    /** Kendi rolu olan konular (yetkili sikayeti gibi) oyunda yalniz yoneticilere gorunur. */
    public boolean sees(CommandSender s, String topic) {
        Topic x = plugin.ticketRules().topics.get(topic);
        return s.hasPermission(STAFF) && (x == null || x.roles.isEmpty() || s.hasPermission("roseac.admin"));
    }

    public List<Ticket> mine(Player p) {
        List<Ticket> out = new ArrayList<>();
        String id = p.getUniqueId().toString();
        for (Ticket t : plugin.discord().tickets()) {
            if (t.uuid.equals(id)) {
                out.add(t);
            }
        }
        return out;
    }

    public List<Ticket> visible(CommandSender s) {
        List<Ticket> out = new ArrayList<>();
        for (Ticket t : plugin.discord().tickets()) {
            if (sees(s, t.topic)) {
                out.add(t);
            }
        }
        return out;
    }

    private void send(CommandSender to, String key, Object... args) {
        plugin.messages().send(to, "destek." + key, args);
    }

    /** Arka plandan gelen sonuc oyunda soylenir. */
    private void later(CommandSender to, String key, Object... args) {
        Sched.later(plugin, () -> send(to, key, args), 1);
    }

    private static TextComponent link(String text, String command, String hover) {
        TextComponent c = new TextComponent(TextComponent.fromLegacyText(text));
        c.setClickEvent(new ClickEvent(command.endsWith(" ") ? ClickEvent.Action.SUGGEST_COMMAND : ClickEvent.Action.RUN_COMMAND, command));
        c.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, new Text(TextComponent.fromLegacyText(hover))));
        return c;
    }

    // ------------------------------------------------------------------ talep acma

    /** Menuden konu secildi: gerekenler sohbetten sorulur. */
    public void begin(Player p, Topic topic) {
        if (!plugin.discord().helping()) {
            send(p, "sonuc.kapali");
            return;
        }
        Draft d = new Draft();
        d.topic = topic;
        ask(p, d);
    }

    private void ask(Player p, Draft d) {
        d.until = System.currentTimeMillis() + PATIENCE;
        drafts.put(p.getUniqueId(), d);
        if (d.reply != null) {
            send(p, "yaz-cevap", "no", d.reply.id, "oyuncu", d.reply.name);
        } else if (d.topic.target && d.target.isEmpty()) {
            send(p, "yaz-hedef", "konu", d.topic.name);
        } else {
            send(p, "yaz-metin", "konu", d.topic.name, "soru", d.topic.hint);
        }
        Compat.sound(p, "block.note_block.pling", 0.7f, 1.4f);
    }

    /** Yetkilinin sohbete yazacagi sonraki ileti bu talebe gider. */
    public void reply(Player p, Ticket t) {
        Draft d = new Draft();
        d.reply = t;
        ask(p, d);
    }

    /** LOWEST: susturulmus oyuncu da destek isteyebilir, yazdigi genel sohbete ve filtreye girmez. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(AsyncPlayerChatEvent e) {
        Player p = e.getPlayer();
        Draft d = drafts.get(p.getUniqueId());
        if (d == null || plugin.controls().of(p.getUniqueId()) != null || plugin.controls().by(p) != null) {
            return;
        }
        drafts.remove(p.getUniqueId());
        if (System.currentTimeMillis() > d.until) {
            return;
        }
        e.setCancelled(true);
        String text = StaffChat.clean(e.getMessage());
        Sched.player(plugin, p, () -> heard(p, d, text));
    }

    private void heard(Player p, Draft d, String text) {
        if (text.equalsIgnoreCase("iptal") || text.equalsIgnoreCase("cancel")) {
            send(p, "vazgecildi");
        } else if (d.reply != null) {
            say(p, d.reply, text, true);
        } else if (d.topic.target && d.target.isEmpty()) {
            if (Staff.valid(text)) {
                d.target = text;
            } else {
                send(p, "ad-olmaz");
            }
            ask(p, d);
        } else {
            open(p, d.topic, d.target, text);
        }
    }

    public void open(Player p, Topic topic, String target, String text) {
        if (text.length() < 5) {
            send(p, "kisa");
            return;
        }
        Ticket t = new Ticket();
        t.time = System.currentTimeMillis();
        t.topic = topic.id;
        t.uuid = p.getUniqueId().toString();
        t.name = p.getName();
        t.target = target;
        t.text = text;
        send(p, "aciliyor");
        plugin.discord().ticket(t, topic, (why, seconds) -> later(p, "sonuc." + why, "no", t.id, "sure", seconds, "adet", plugin.ticketRules().limit));
    }

    // ------------------------------------------------------------------ yazisma

    public void say(CommandSender from, Ticket t, String text, boolean staff) {
        long now = System.currentTimeMillis();
        String clean = StaffChat.clean(text);
        if (from instanceof Player && now - spoke.getOrDefault(((Player) from).getUniqueId(), 0L) < 1500) {
            send(from, "yavas");
            return;
        }
        if (clean.isEmpty()) {
            return;
        }
        if (from instanceof Player) {
            spoke.put(((Player) from).getUniqueId(), now);
        }
        String name = from instanceof Player ? from.getName() : plugin.messages().plain("yetkilisohbet.konsol");
        plugin.discord().ticketSay(t, name, staff, clean, ok -> {
            later(from, ok ? "gitti" : "gitmedi", "no", t.id, "mesaj", clean);
            if (ok && staff) {
                news(t, "cevap", "yetkili", name, "mesaj", clean);
            }
        });
        if (!staff) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (!p.equals(from) && sees(p, t.topic) && (t.owner.isEmpty() || t.owner.equals(p.getName()))) {
                    p.spigot().sendMessage(link(plugin.messages().text("destek.oyuncu-yazdi", "no", t.id, "oyuncu", name, "mesaj", clean), "/destek cevap " + t.id + " ", plugin.messages().text("destek.tikla-cevap")));
                }
            }
        }
    }

    public void close(CommandSender by, Ticket t, String reason) {
        String name = by instanceof Player ? by.getName() : plugin.messages().plain("yetkilisohbet.konsol");
        plugin.discord().ticketClose(t, name, StaffChat.clean(reason), ok -> later(by, ok ? "kapatildi" : "kapatilamadi", "no", t.id));
    }

    /** Yeni talep; bot is parcaciginda cagrilir. */
    public void opened(Ticket t, Topic topic, int files) {
        plugin.getLogger().info("Destek talebi #" + t.id + ": " + topic.name + ", " + t.name);
        Sched.later(plugin, () -> {
            String shown = t.text.replaceAll("\\s+", " ");
            TextComponent c = link(plugin.messages().text("destek.yeni", "no", t.id, "konu", topic.name, "oyuncu", t.name, "mesaj", (shown.length() > 90 ? shown.substring(0, 90) + "..." : shown) + (files > 0 ? " [" + files + " dosya]" : "")),
                    "/destek cevap " + t.id + " ", plugin.messages().text("destek.tikla-cevap"));
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (sees(p, t.topic) && !p.getUniqueId().toString().equals(t.uuid)) {
                    p.spigot().sendMessage(c);
                }
            }
            if (!t.verified()) {
                Player p = Bukkit.getPlayerExact(t.name);
                if (p != null) {
                    prove(p, t);
                }
            }
        }, 1);
    }

    /** Discord'dan bu oyuncunun adiyla acilmis talep: gercekten o mu. */
    private void prove(Player p, Ticket t) {
        p.spigot().sendMessage(new TextComponent(TextComponent.fromLegacyText(plugin.messages().text("destek.dogrula", "no", t.id, "konu", topic(t), "hesap", t.account))));
        p.spigot().sendMessage(link(plugin.messages().text("destek.dogrula-dugme"), "/destek onayla " + t.id, plugin.messages().text("destek.dogrula-ipucu")));
    }

    public void confirm(Player p, long id) {
        for (Ticket t : plugin.discord().tickets()) {
            if (t.id == id && t.name.equalsIgnoreCase(p.getName())) {
                synchronized (t) {
                    if (t.verified()) {
                        break;
                    }
                    t.name = p.getName();
                    t.uuid = p.getUniqueId().toString();
                }
                plugin.discord().ticketVerified(t);
                send(p, "dogrulandi", "no", id);
                return;
            }
        }
        send(p, "bulunamadi");
    }

    /** Talebi acana haber: oyundaysa hemen, degilse girince. Her is parcacigindan cagrilabilir. */
    public void news(Ticket t, String key, Object... args) {
        if (!t.verified()) {
            return;
        }
        Object[] all = new Object[args.length + 4];
        System.arraycopy(args, 0, all, 0, args.length);
        all[args.length] = "no";
        all[args.length + 1] = t.id;
        all[args.length + 2] = "konu";
        all[args.length + 3] = topic(t);
        String line = plugin.messages().text("destek." + key, all);
        Sched.later(plugin, () -> {
            Player p = Bukkit.getPlayer(UUID.fromString(t.uuid));
            if (p == null) {
                if (!key.equals("ilgilenen")) {
                    List<String> kept = new ArrayList<>(plugin.state().list("destek.haber." + t.uuid));
                    kept.add(line);
                    plugin.state().set("destek.haber." + t.uuid, new ArrayList<>(kept.subList(Math.max(0, kept.size() - KEPT), kept.size())));
                }
                return;
            }
            p.spigot().sendMessage(key.equals("cevap") ? link(line, "/destek yaz ", plugin.messages().text("destek.tikla-yaz")) : new TextComponent(TextComponent.fromLegacyText(line)));
            Compat.sound(p, "entity.experience_orb.pickup", 0.7f, 1.2f);
        }, 1);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        String key = "destek.haber." + p.getUniqueId();
        // Giris yazilarinin arasinda kaybolmasin
        Sched.later(plugin, () -> {
            if (!p.isOnline()) {
                return;
            }
            List<String> kept = plugin.state().list(key);
            if (!kept.isEmpty()) {
                plugin.state().set(key, null);
                send(p, "girince");
                kept.forEach(p::sendMessage);
            }
            for (Ticket t : plugin.discord().tickets()) {
                if (!t.verified() && t.name.equalsIgnoreCase(p.getName())) {
                    prove(p, t);
                }
            }
            int waiting = 0;
            for (Ticket t : visible(p)) {
                waiting += t.owner.isEmpty() ? 1 : 0;
            }
            if (waiting > 0) {
                p.spigot().sendMessage(link(plugin.messages().text("destek.bekleyen", "adet", waiting), "/destek talepler", ChatColor.GRAY + "/destek talepler"));
            }
        }, 80);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        drafts.remove(e.getPlayer().getUniqueId());
        spoke.remove(e.getPlayer().getUniqueId());
    }
}
