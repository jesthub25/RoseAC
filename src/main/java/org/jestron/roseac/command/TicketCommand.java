package org.jestron.roseac.command;

import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.config.TicketRules.Topic;
import org.jestron.roseac.gui.TicketMenu;
import org.jestron.roseac.server.Support;
import org.jestron.roseac.violation.Staff;
import org.jestron.roseac.violation.Tickets.Ticket;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** /destek [ac | yaz | kapat | talepler | cevap] */
public final class TicketCommand implements TabExecutor {

    private final RoseAC plugin;

    public TicketCommand(RoseAC plugin) {
        this.plugin = plugin;
    }

    private static String rest(String[] a, int from) {
        return a.length <= from ? "" : String.join(" ", Arrays.copyOfRange(a, from, a.length)).trim();
    }

    private static long number(String s) {
        String n = s.startsWith("#") ? s.substring(1) : s;
        return n.matches("\\d{1,18}") ? Long.parseLong(n) : 0;
    }

    private static Ticket pick(List<Ticket> all, long id) {
        for (Ticket t : all) {
            if (t.id == id) {
                return t;
            }
        }
        return null;
    }

    private void usage(CommandSender s, String text) {
        plugin.messages().send(s, "komut.kullanim", "kullanim", text);
    }

    @Override
    public boolean onCommand(CommandSender s, Command command, String label, String[] a) {
        Support d = plugin.support();
        String w = a.length == 0 ? "" : a[0].toLowerCase(Locale.ROOT);
        boolean staff = s.hasPermission(Support.STAFF);
        Player p = s instanceof Player ? (Player) s : null;
        if (!staff && !s.hasPermission(Support.PERMISSION)) {
            plugin.messages().send(s, "komut.izin-yok");
            return true;
        }
        if (!plugin.discord().helping()) {
            plugin.messages().send(s, "destek.sonuc.kapali");
            return true;
        }
        switch (w) {
            case "ac":
            case "aç":
            case "": {
                Topic topic = a.length > 1 ? plugin.ticketRules().topics.get(a[1].toLowerCase(Locale.ROOT)) : null;
                if (p == null) {
                    list(s);
                } else if (topic == null) {
                    TicketMenu.show(plugin, p);
                } else if (!topic.target && a.length > 2) {
                    d.open(p, topic, "", rest(a, 2));
                } else if (topic.target && a.length > 3 && Staff.valid(a[2])) {
                    d.open(p, topic, a[2], rest(a, 3));
                } else {
                    d.begin(p, topic);
                }
                return true;
            }
            case "yaz": {
                List<Ticket> mine = p == null ? new ArrayList<>() : d.mine(p);
                Ticket t = a.length > 2 ? pick(mine, number(a[1])) : null;
                String text = rest(a, t == null ? 1 : 2);
                if (mine.isEmpty()) {
                    plugin.messages().send(s, "destek.talebin-yok");
                } else if (text.isEmpty()) {
                    usage(s, "/destek yaz <mesaj>");
                } else {
                    // Numara yazmadiysa en son actigi
                    d.say(s, t == null ? mine.get(mine.size() - 1) : t, text, false);
                }
                return true;
            }
            case "kapat": {
                List<Ticket> mine = p == null ? new ArrayList<>() : d.mine(p);
                long id = a.length > 1 ? number(a[1]) : 0;
                Ticket own = id == 0 && mine.size() == 1 ? mine.get(0) : pick(mine, id), any = pick(d.visible(s), id);
                if (any != null) {
                    d.close(s, any, rest(a, 2));
                } else if (own != null && plugin.ticketRules().ownerCloses) {
                    d.close(s, own, rest(a, id == 0 ? 1 : 2));
                } else if (own != null) {
                    plugin.messages().send(s, "komut.izin-yok");
                } else if (id == 0) {
                    usage(s, "/destek kapat <no>" + (staff ? " [sebep]" : ""));
                } else {
                    plugin.messages().send(s, "destek.bulunamadi");
                }
                return true;
            }
            case "onayla":
                if (p != null) {
                    d.confirm(p, a.length > 1 ? number(a[1]) : 0);
                }
                return true;
            case "talepler":
            case "liste":
                if (!staff) {
                    plugin.messages().send(s, "komut.izin-yok");
                } else if (p != null) {
                    TicketMenu.list(plugin, p, 0);
                } else {
                    list(s);
                }
                return true;
            case "cevap": {
                Ticket t = a.length > 1 ? pick(d.visible(s), number(a[1])) : null;
                if (!staff) {
                    plugin.messages().send(s, "komut.izin-yok");
                } else if (a.length < 3) {
                    usage(s, "/destek cevap <no> <mesaj>");
                } else if (t == null) {
                    plugin.messages().send(s, "destek.bulunamadi");
                } else {
                    d.say(s, t, rest(a, 2), true);
                }
                return true;
            }
            default:
                for (String l : plugin.messages().lines(staff ? "destek.yardim-yetkili" : "destek.yardim")) {
                    s.sendMessage(l);
                }
                return true;
        }
    }

    private void list(CommandSender s) {
        List<Ticket> all = plugin.support().visible(s);
        plugin.messages().send(s, "destek.liste-baslik", "adet", all.size());
        for (Ticket t : all) {
            plugin.messages().send(s, "destek.liste-satir", "no", t.id, "konu", plugin.support().topic(t), "oyuncu", t.name, "ilgilenen", t.owner.isEmpty() ? "-" : t.owner);
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command command, String label, String[] a) {
        List<String> out = new ArrayList<>();
        boolean staff = s.hasPermission(Support.STAFF);
        if (a.length == 1) {
            out.addAll(Arrays.asList("ac", "yaz", "kapat"));
            if (staff) {
                out.addAll(Arrays.asList("talepler", "cevap"));
            }
        } else if (a.length == 2 && a[0].equalsIgnoreCase("ac")) {
            out.addAll(plugin.ticketRules().topics.keySet());
        } else if (a.length == 2 && (staff && a[0].equalsIgnoreCase("cevap") || a[0].equalsIgnoreCase("kapat"))) {
            List<Ticket> all = new ArrayList<>(plugin.support().visible(s));
            if (s instanceof Player && a[0].equalsIgnoreCase("kapat")) {
                all.addAll(plugin.support().mine((Player) s));
            }
            for (Ticket t : all) {
                if (!out.contains(String.valueOf(t.id))) {
                    out.add(String.valueOf(t.id));
                }
            }
        }
        String typed = a[a.length - 1].toLowerCase(Locale.ROOT);
        out.removeIf(x -> !x.startsWith(typed));
        return out;
    }
}
