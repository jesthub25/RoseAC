package org.jestron.roseac.command;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.compat.Sched;
import org.jestron.roseac.config.Punishments;
import org.jestron.roseac.gui.BansMenu;
import org.jestron.roseac.gui.RecordMenu;
import org.jestron.roseac.violation.Ban;
import org.jestron.roseac.violation.Bans;
import org.jestron.roseac.violation.Staff;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** /ban, /unban, /banip, /banlar ve /bansorgu. */
public final class BanCommand implements TabExecutor {

    /** Konsol sayfasi. */
    private static final int PAGE = 15;

    /** Komuttaki sure ve sebep. */
    static final class Terms {
        /** Anlasilmadiysa -1. */
        long ms;
        String reason;
        /** Sure yazilmis mi. */
        boolean timed;
    }

    private final RoseAC plugin;

    public BanCommand(RoseAC plugin) {
        this.plugin = plugin;
    }

    /** "7d Hile", "3 gün Hile", "0 Hile", "Hile yapıyor": ilk kelime sure degilse hepsi sebeptir. */
    static Terms terms(String[] a, int from, long fallback) {
        Terms t = new Terms();
        t.ms = fallback;
        int next = from;
        if (a.length > from) {
            String w = a[from];
            if (w.matches("\\d+") && !w.equals("0")) {
                // "3 gün" iki kelime olabilir; birimsiz sayi belirsizdir
                long ms = a.length > from + 1 ? Punishments.duration(w + a[from + 1]) : 0;
                t.ms = ms > 0 ? ms : -1;
                t.timed = true;
                next = from + 2;
            } else if (Punishments.length(w) >= 0) {
                t.ms = Punishments.length(w);
                t.timed = true;
                next = from + 1;
            } else if (w.matches("\\d+\\p{L}{1,7}(\\d+\\p{L}{1,7})*")) {
                // 7x gibi: sebep sanilip suresiz yasaga donusmesin
                t.ms = -1;
                t.timed = true;
            }
        }
        t.reason = next >= a.length ? "" : String.join(" ", Arrays.copyOfRange(a, next, a.length));
        return t;
    }

    @Override
    public boolean onCommand(CommandSender s, Command command, String label, String[] a) {
        if (!s.hasPermission("roseac.ban")) {
            plugin.messages().send(s, "komut.izin-yok");
            return true;
        }
        run(s, command.getName().toLowerCase(Locale.ROOT), a);
        return true;
    }

    /** /roseac ban, af, banlar ve bansorgu da buraya gelir. @param a komuttan sonrasi */
    void run(CommandSender s, String what, String[] a) {
        if (what.equals("banlar")) {
            list(s, a.length == 0 ? 1 : number(a[0]));
        } else if (a.length == 0) {
            plugin.messages().send(s, "yasak.kullanim-" + what);
        } else if (what.equals("bansorgu")) {
            info(s, a[0]);
        } else if (what.equals("unban")) {
            s.sendMessage(plugin.staff().unban(new Staff.Actor(s), a[0], String.join(" ", Arrays.copyOfRange(a, 1, a.length))).text.split("\n"));
        } else {
            Terms t = terms(a, 1, plugin.banRules().fallback);
            if (t.ms < 0) {
                plugin.messages().send(s, "yasak.sure-anlasilmadi", "sure", a[1]);
            } else if (plugin.banRules().needReason && t.reason.trim().isEmpty()) {
                plugin.messages().send(s, "yasak.sebep-yaz");
            } else {
                Staff.Actor by = new Staff.Actor(s);
                s.sendMessage((what.equals("banip") ? plugin.staff().banAddress(by, a[0], t.ms, t.reason) : plugin.staff().ban(by, a[0], t.ms, t.reason)).text.split("\n"));
            }
        }
    }

    private static int number(String s) {
        return s.matches("\\d{1,6}") ? Math.max(1, Integer.parseInt(s)) : 1;
    }

    private void list(CommandSender s, int page) {
        if (s instanceof Player) {
            BansMenu.show(plugin, (Player) s, page - 1);
            return;
        }
        List<Ban> all = plugin.bans().list();
        if (all.isEmpty()) {
            plugin.messages().send(s, "yasak.liste-bos");
            return;
        }
        int pages = (all.size() + PAGE - 1) / PAGE, now = Math.min(page, pages);
        plugin.messages().send(s, "yasak.liste-baslik", "adet", all.size(), "sayfa", now, "sayfalar", pages);
        for (Ban b : all.subList((now - 1) * PAGE, Math.min(all.size(), now * PAGE))) {
            plugin.messages().send(s, "yasak.liste-satir", args(b));
        }
    }

    private Object[] args(Ban b) {
        String none = plugin.messages().text("yasak.suresiz");
        return new Object[]{"no", b.number(), "oyuncu", b.shown(), "sebep", b.reason, "yetkili", b.by, "tarih", Bans.date(b.time), "kaynak", b.source,
                "sure", b.until == 0 ? none : Punishments.format(b.length()), "kalan", b.until == 0 ? none : Punishments.format(Math.max(60_000L, b.left(System.currentTimeMillis())))};
    }

    private void info(CommandSender s, String name) {
        if (s instanceof Player) {
            RecordMenu.show(plugin, (Player) s, name, RecordMenu.Tab.BAN);
            return;
        }
        Ban now = plugin.bans().of(name);
        plugin.bans().history(name, all -> Sched.later(plugin, () -> {
            if (all == null) {
                plugin.messages().send(s, "yasak.okunamadi");
                return;
            }
            if (now == null) {
                plugin.messages().send(s, "yasak.bilgi-yok", "oyuncu", name);
            } else {
                plugin.messages().send(s, "yasak.bilgi", args(now));
            }
            for (Ban b : all) {
                if (b.removedBy != null) {
                    plugin.messages().send(s, "yasak.eski-satir", "no", b.number(), "tarih", Bans.date(b.time), "sebep", b.reason, "yetkili", b.by,
                            "sure", b.until == 0 ? plugin.messages().text("yasak.suresiz") : Punishments.format(b.length()), "kaldiran", b.removedBy,
                            "nasil", b.removedReason.isEmpty() ? plugin.messages().text("yasak.kaldirildi") : b.removedReason);
                }
            }
        }, 1));
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command command, String label, String[] a) {
        return s.hasPermission("roseac.ban") ? complete(s, command.getName().toLowerCase(Locale.ROOT), a) : new ArrayList<>();
    }

    List<String> complete(CommandSender s, String what, String[] a) {
        List<String> out = new ArrayList<>();
        String typed = a.length == 0 ? "" : a[a.length - 1].toLowerCase(Locale.ROOT);
        if (what.equals("banlar") || a.length == 0) {
            return out;
        }
        if (a.length == 1) {
            if (what.equals("unban") || what.equals("bansorgu")) {
                for (Ban b : plugin.bans().list()) {
                    if (b.address()) {
                        if (what.equals("unban")) {
                            out.add("#" + b.number());
                        }
                    } else {
                        out.add(b.name);
                    }
                }
            }
            if (!what.equals("unban")) {
                for (Player p : Bukkit.getOnlinePlayers()) {
                    if (plugin.vanish().sees(s, p)) {
                        out.add(p.getName());
                    }
                }
            }
        } else if (a.length == 2 && (what.equals("ban") || what.equals("banip"))) {
            out.addAll(Arrays.asList("30m", "12h", "1d", "7d", "30d", "0"));
        } else if (a.length == 3 && (what.equals("ban") || what.equals("banip"))) {
            out.addAll(plugin.messages().lines("yasak.hazir-sebepler"));
        }
        out.removeIf(n -> !n.toLowerCase(Locale.ROOT).startsWith(typed));
        return out.size() > 100 ? new ArrayList<>(out.subList(0, 100)) : out;
    }
}
