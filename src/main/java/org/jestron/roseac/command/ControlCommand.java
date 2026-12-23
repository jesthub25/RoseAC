package org.jestron.roseac.command;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.config.Punishments;
import org.jestron.roseac.control.Caller;
import org.jestron.roseac.control.Controls;
import org.jestron.roseac.control.Session;
import org.jestron.roseac.gui.ControlMenu;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** /kontrol, /itiraf ve /temiz. Kontroldeki oyuncunun yazdiklari buraya gelmeden ControlListener'da islenir. */
public final class ControlCommand implements TabExecutor {

    private static final List<String> SUBS = Arrays.asList("ban", "iptal", "sure", "kod", "izin", "liste", "istatistik");

    private final RoseAC plugin;

    public ControlCommand(RoseAC plugin) {
        this.plugin = plugin;
    }

    private void say(CommandSender to, String key, Object... args) {
        plugin.messages().send(to, key, args);
    }

    @Override
    public boolean onCommand(CommandSender s, Command command, String label, String[] a) {
        Controls c = plugin.controls();
        if (command.getName().equals("itiraf") || !s.hasPermission("roseac.kontrol")) {
            say(s, "kontrol.kontrolde-degilsin");
            return true;
        }
        Session own = s instanceof Player ? c.by((Player) s) : null;
        if (command.getName().equals("temiz")) {
            if (a.length == 0 && own == null) {
                say(s, "komut.kullanim", "kullanim", "/temiz <oyuncu>");
            } else {
                c.clean(Caller.of(s), a.length > 0 ? a[0] : own.name, a.length > 1 ? String.join(" ", Arrays.copyOfRange(a, 1, a.length)) : "");
            }
            return true;
        }
        String sub = a.length == 0 ? "" : a[0].toLowerCase(Locale.ROOT).replace('ü', 'u');
        switch (sub) {
            case "":
                if (own != null) {
                    ControlMenu.show(plugin, (Player) s, own);
                    break;
                }
                say(s, "kontrol.yardim");
                list(s);
                break;
            case "liste":
                list(s);
                break;
            case "istatistik":
                c.statistics(s);
                break;
            case "ban":
                if (own == null) {
                    say(s, "kontrol.kontrol-yok");
                } else {
                    long ms = a.length > 1 ? Punishments.length(a[1]) : -1;
                    c.ban(Caller.of(s), own.name, ms, String.join(" ", Arrays.copyOfRange(a, ms < 0 ? 1 : 2, a.length)));
                }
                break;
            case "iptal":
                if (own == null && a.length < 2) {
                    say(s, "komut.kullanim", "kullanim", "/kontrol iptal <oyuncu>");
                } else {
                    c.cancel(Caller.of(s), a.length > 1 ? a[1] : own.name);
                }
                break;
            case "sure":
            case "kod":
            case "izin":
                if (own == null) {
                    say(s, "kontrol.kontrol-yok");
                } else if (sub.equals("sure")) {
                    c.extend(Caller.of(s), own.name);
                } else if (sub.equals("kod")) {
                    c.toggleCode(Caller.of(s), own.name);
                } else {
                    c.toggleLeave(Caller.of(s), own.name);
                }
                break;
            default:
                if (s instanceof Player) {
                    c.pull(Caller.of(s), a[0]);
                } else {
                    say(s, "komut.yalniz-oyuncu");
                }
                break;
        }
        return true;
    }

    private void list(CommandSender s) {
        Collection<Session> all = plugin.controls().active();
        if (all.isEmpty()) {
            say(s, "kontrol.liste-bos");
        }
        for (Session x : all) {
            say(s, "kontrol.liste-satir", "oyuncu", x.name, "yetkili", x.staffName, "durum", x.state());
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command command, String alias, String[] a) {
        if (!s.hasPermission("roseac.kontrol") || a.length == 0 || command.getName().equals("itiraf")) {
            return Collections.emptyList();
        }
        List<String> out = new ArrayList<>();
        boolean clean = command.getName().equals("temiz");
        if (a.length == 1 && clean || a.length == 2 && a[0].equalsIgnoreCase("iptal")) {
            plugin.controls().active().forEach(x -> out.add(x.name));
        } else if (a.length == 1) {
            boolean busy = s instanceof Player && plugin.controls().by((Player) s) != null;
            if (busy) {
                out.addAll(SUBS);
            } else {
                out.add("liste");
                out.add("istatistik");
                for (Player p : Bukkit.getOnlinePlayers()) {
                    if (!p.equals(s) && !p.hasPermission("roseac.kontrol") && plugin.vanish().sees(s, p)) {
                        out.add(p.getName());
                    }
                }
            }
        } else if (a.length == 2 && a[0].equalsIgnoreCase("ban")) {
            for (long ms : plugin.rules().bans) {
                out.add(ms == 0 ? "0" : Punishments.brief(ms));
            }
        }
        String typed = a[a.length - 1].toLowerCase(Locale.ROOT);
        out.removeIf(x -> !x.toLowerCase(Locale.ROOT).startsWith(typed));
        return out;
    }
}
