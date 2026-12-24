package org.jestron.roseac.command;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.chat.ChatGuard;
import org.jestron.roseac.compat.Sched;
import org.jestron.roseac.gui.ChatMenu;
import org.jestron.roseac.gui.DeedsMenu;
import org.jestron.roseac.gui.PenaltyMenu;
import org.jestron.roseac.gui.StaffMenu;
import org.jestron.roseac.server.Duty;
import org.jestron.roseac.violation.Bans;
import org.jestron.roseac.violation.Limits;
import org.jestron.roseac.violation.Log;
import org.jestron.roseac.violation.Staff;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** /sohbet, /ceza ve /yetkilikontrol. */
public final class ToolCommand implements TabExecutor {

    private final RoseAC plugin;

    public ToolCommand(RoseAC plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender s, Command command, String label, String[] a) {
        run(s, command.getName().toLowerCase(Locale.ROOT), a);
        return true;
    }

    /** Izin adi komuttan eski: verilmis izinler bozulmasin. */
    private static String permission(String what) {
        return "roseac." + (what.equals("yetkilikontrol") ? "karne" : what);
    }

    /** Yetki sinirini sifirlar; yalniz sinira takilmayanlar yapabilir. */
    public static void reset(RoseAC plugin, CommandSender s, String who) {
        if (!s.hasPermission(Limits.EXEMPT)) {
            plugin.messages().send(s, "komut.izin-yok");
        } else if (who.isEmpty()) {
            plugin.messages().send(s, "komut.kullanim", "kullanim", "/yetkilikontrol sifirla <yetkili>");
        } else {
            int n = plugin.limits().reset(who);
            plugin.messages().send(s, n > 0 ? "sinir.sifirlandi" : "sinir.sayilan-yok", "yetkili", who, "adet", n);
            if (n > 0 && s instanceof Player) {
                plugin.getLogger().info(s.getName() + ": " + who + " yetki sınırını sıfırladı (" + n + ")");
            }
        }
    }

    void run(CommandSender s, String what, String[] a) {
        if (!s.hasPermission(permission(what))) {
            plugin.messages().send(s, "komut.izin-yok");
        } else if (what.equals("sohbet")) {
            chat(s, a);
        } else if (what.equals("yetkilikontrol")) {
            if (a.length > 0 && a[0].toLowerCase(Locale.ROOT).replace('ı', 'i').equals("sifirla")) {
                reset(plugin, s, String.join(" ", Arrays.copyOfRange(a, 1, a.length)));
            } else {
                card(s, a.length == 0 ? "" : a[0]);
            }
        } else if (a.length == 0) {
            plugin.messages().send(s, "komut.kullanim", "kullanim", "/ceza <oyuncu>");
        } else if (!(s instanceof Player)) {
            plugin.messages().send(s, "komut.yalniz-oyuncu");
        } else if (!Staff.valid(a[0])) {
            plugin.messages().send(s, "komut.gecersiz", "deger", a[0]);
        } else {
            PenaltyMenu.show(plugin, (Player) s, a[0]);
        }
    }

    // ------------------------------------------------------------------ sohbet

    private void chat(CommandSender s, String[] a) {
        String w = a.length == 0 ? "" : a[0].toLowerCase(Locale.ROOT);
        Staff.Actor by = new Staff.Actor(s);
        switch (w) {
            case "kilitle":
            case "kapat":
                s.sendMessage(plugin.staff().lockChat(by, true).text);
                return;
            case "ac":
            case "aç":
                s.sendMessage(plugin.staff().lockChat(by, false).text);
                return;
            case "temizle":
                s.sendMessage(plugin.staff().clearChat(by).text);
                return;
            case "yavas":
            case "yavaş": {
                String n = a.length < 2 ? "5" : a[1].equalsIgnoreCase("kapat") ? "0" : a[1].replaceFirst("(?i)(s|sn)$", "");
                if (!n.matches("\\d{1,3}") || Integer.parseInt(n) > ChatGuard.MAX_SLOW) {
                    plugin.messages().send(s, "komut.gecersiz", "deger", a[1]);
                } else {
                    s.sendMessage(plugin.staff().slowChat(by, Integer.parseInt(n)).text);
                }
                return;
            }
            default:
                if (s instanceof Player && (w.isEmpty() || w.equals("menu") || w.equals("ayar"))) {
                    ChatMenu.show(plugin, (Player) s);
                } else {
                    plugin.messages().send(s, "komut.kullanim", "kullanim", "/sohbet <kilitle|ac|temizle|yavas <saniye>>");
                }
        }
    }

    // ------------------------------------------------------------------ karne

    private void card(CommandSender s, String who) {
        if (!plugin.log().database()) {
            plugin.messages().send(s, "komut.kayit-kapali");
        } else if (!who.isEmpty()) {
            deeds(plugin, s, who);
        } else if (s instanceof Player) {
            StaffMenu.show(plugin, (Player) s, 30, 0);
        } else {
            plugin.log().cards(System.currentTimeMillis() - 30 * 86_400_000L, all -> Sched.later(plugin, () -> {
                plugin.messages().send(s, all == null || all.isEmpty() ? "karne.bos" : "karne.baslik", "gun", 30);
                for (Log.Card c : all == null ? new ArrayList<Log.Card>() : all) {
                    plugin.messages().send(s, "karne.satir", args(c));
                }
            }, 1));
        }
    }

    /** Yetkilinin son islemleri. */
    public static void deeds(RoseAC plugin, CommandSender s, String who) {
        if (s instanceof Player) {
            DeedsMenu.show(plugin, (Player) s, who);
            return;
        }
        plugin.log().deeds(who, 15, all -> Sched.later(plugin, () -> {
            plugin.messages().send(s, all.isEmpty() ? "karne.islem-yok" : "karne.islem-baslik", "yetkili", who);
            for (Log.Deed d : all) {
                plugin.messages().send(s, "karne.islem", "tarih", Bans.date(d.time), "tur", d.kind.replace("yetkili-", ""), "oyuncu", d.player, "sebep", d.reason);
            }
        }, 1));
    }

    public static Object[] args(Log.Card c) {
        return new Object[]{"yetkili", c.name.equals("CONSOLE") ? "Konsol" : c.name, "ban", c.bans, "mute", c.mutes, "uyari", c.warnings, "kick", c.kicks, "kontrol", c.controls, "rapor", c.reports, "not", c.notes,
                "kaldirilan", c.lifted, "toplam", c.total(), "sure", hours(c.minutes), "aktif", hours(c.active), "gizli", hours(c.hidden),
                "son", c.last == 0 ? "-" : Bans.date(c.last)};
    }

    public static String hours(int minutes) {
        return minutes < 60 ? minutes + " dk" : minutes / 60 + " sa" + (minutes % 60 > 0 ? " " + minutes % 60 + " dk" : "");
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command command, String label, String[] a) {
        return complete(s, command.getName().toLowerCase(Locale.ROOT), a);
    }

    List<String> complete(CommandSender s, String what, String[] a) {
        List<String> out = new ArrayList<>();
        if (!s.hasPermission(permission(what)) || a.length == 0) {
            return out;
        }
        if (what.equals("sohbet")) {
            if (a.length == 1) {
                out.addAll(Arrays.asList("menu", "kilitle", "ac", "temizle", "yavas"));
            } else if (a.length == 2 && a[0].toLowerCase(Locale.ROOT).startsWith("yava")) {
                out.addAll(Arrays.asList("3", "5", "10", "30", "kapat"));
            }
        } else if (a.length == 1 || a.length == 2 && what.equals("yetkilikontrol") && a[0].equalsIgnoreCase("sifirla")) {
            if (a.length == 1 && what.equals("yetkilikontrol") && s.hasPermission(Limits.EXEMPT)) {
                out.add("sifirla");
            }
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (plugin.vanish().sees(s, p) && (what.equals("ceza") || Duty.staff(p))) {
                    out.add(p.getName());
                }
            }
        }
        String typed = a[a.length - 1].toLowerCase(Locale.ROOT);
        out.removeIf(n -> !n.toLowerCase(Locale.ROOT).startsWith(typed));
        return out;
    }
}
