package org.jestron.roseac.command;

import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.control.Areas;
import org.jestron.roseac.control.Controls;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** /kontrolalani: kontrol odalari, yetkilinin duracagi yer ve kontrol sonrasi cikis. */
public final class AreaCommand implements TabExecutor {

    private static final List<String> SUBS = Arrays.asList("oyuncu", "yetkili", "oda", "cikis", "liste", "git", "sil");

    private final RoseAC plugin;

    public AreaCommand(RoseAC plugin) {
        this.plugin = plugin;
    }

    private void say(CommandSender to, String key, Object... args) {
        plugin.messages().send(to, "kontrol.alan." + key, args);
    }

    @Override
    public boolean onCommand(CommandSender s, Command command, String label, String[] a) {
        if (!(s instanceof Player)) {
            plugin.messages().send(s, "komut.yalniz-oyuncu");
            return true;
        }
        if (!s.hasPermission("roseac.admin")) {
            plugin.messages().send(s, "komut.izin-yok");
            return true;
        }
        Player p = (Player) s;
        Controls c = plugin.controls();
        String sub = a.length == 0 ? "" : a[0].toLowerCase(Locale.ROOT).replace('ı', 'i').replace('ş', 's').replace('ç', 'c');
        String name = a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "ana";
        if (!name.matches("[a-z0-9_-]{1,24}")) {
            plugin.messages().send(s, "komut.gecersiz", "deger", a[1]);
            return true;
        }
        Areas.Area area = c.areas().get(name);
        switch (sub) {
            case "oyuncu":
            case "olustur":
                if (c.set(p, name, p.getLocation(), null)) {
                    say(p, area == null || area.staff == null ? "oyuncu-ayarlandi-devam" : "oyuncu-ayarlandi", "alan", name);
                }
                break;
            case "yetkili":
                if (c.set(p, name, null, p.getLocation())) {
                    say(p, area == null || area.player == null ? "yetkili-ayarlandi-devam" : "yetkili-ayarlandi", "alan", name);
                }
                break;
            case "oda": {
                Location[] at = Room.build(p.getLocation());
                if (at == null) {
                    say(p, "oda-dolu");
                } else if (c.set(p, name, at[0], at[1])) {
                    // Taban ayak hizasina gelir: kuran kisi bloga gomulmesin
                    c.visit(p, c.areas().get(name));
                    say(p, "oda-kuruldu", "alan", name);
                }
                break;
            }
            case "cikis":
                if (a.length > 1 && name.equals("sil")) {
                    if (c.exit(p, null)) {
                        say(p, "cikis-silindi");
                    }
                } else if (c.exit(p, p.getLocation())) {
                    say(p, "cikis-ayarlandi");
                }
                break;
            case "sil":
                if (area == null) {
                    say(p, "yok", "alan", name);
                } else if (c.remove(p, name)) {
                    say(p, "silindi", "alan", name);
                }
                break;
            case "git":
                if (area == null || !c.visit(p, area)) {
                    say(p, "yok", "alan", name);
                }
                break;
            case "liste":
                list(p);
                break;
            default:
                say(p, "yardim");
                list(p);
                break;
        }
        return true;
    }

    private void list(Player p) {
        Areas all = plugin.controls().areas();
        for (Areas.Area x : all.all()) {
            say(p, "satir", "alan", x.name, "oyuncu", x.player == null ? "-" : x.player.text(), "yetkili", x.staff == null ? "-" : x.staff.text());
        }
        if (all.all().isEmpty()) {
            say(p, "hic-yok");
        }
        say(p, "cikis", "yer", plugin.controls().exitText());
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command command, String alias, String[] a) {
        if (!s.hasPermission("roseac.admin") || a.length == 0 || a.length > 2) {
            return Collections.emptyList();
        }
        List<String> out = new ArrayList<>();
        if (a.length == 1) {
            out.addAll(SUBS);
        } else if (a[0].equalsIgnoreCase("cikis")) {
            out.add("sil");
        } else if (!a[0].equalsIgnoreCase("liste")) {
            plugin.controls().areas().all().forEach(x -> out.add(x.name));
        }
        String typed = a[a.length - 1].toLowerCase(Locale.ROOT);
        out.removeIf(x -> !x.startsWith(typed));
        return out;
    }
}
