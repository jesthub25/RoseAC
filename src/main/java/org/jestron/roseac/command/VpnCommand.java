package org.jestron.roseac.command;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.compat.Sched;
import org.jestron.roseac.config.VpnRules;
import org.jestron.roseac.gui.VpnMenu;
import org.jestron.roseac.server.Vpn;
import org.jestron.roseac.violation.Staff;

import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** /vpn [bak | izin | izinkaldir | mod | unut] */
public final class VpnCommand implements TabExecutor {

    private final RoseAC plugin;

    public VpnCommand(RoseAC plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender s, Command command, String label, String[] a) {
        run(s, a);
        return true;
    }

    void run(CommandSender s, String[] a) {
        if (!s.hasPermission(Vpn.PERMISSION)) {
            plugin.messages().send(s, "komut.izin-yok");
            return;
        }
        String w = a.length == 0 ? "" : a[0].toLowerCase(Locale.ROOT), name = a.length > 1 ? a[1] : "";
        Staff.Actor by = new Staff.Actor(s);
        switch (w) {
            case "":
            case "menu":
            case "durum":
                if (s instanceof Player) {
                    VpnMenu.show(plugin, (Player) s);
                } else {
                    status(s);
                }
                return;
            case "izin":
            case "izinkaldir":
                if (name.isEmpty()) {
                    plugin.messages().send(s, "komut.kullanim", "kullanim", "/vpn " + w + " <oyuncu>");
                } else {
                    s.sendMessage(plugin.staff().vpn(by, name, w.equals("izin")).text);
                }
                return;
            case "mod": {
                VpnRules.Mode m = null;
                for (VpnRules.Mode x : VpnRules.Mode.values()) {
                    m = x.name().toLowerCase(Locale.ENGLISH).equals(name.toLowerCase(Locale.ENGLISH).replace('ı', 'i')) ? x : m;
                }
                if (m == null) {
                    plugin.messages().send(s, "komut.kullanim", "kullanim", "/vpn mod <engelle|uyar|kapali>");
                } else {
                    s.sendMessage(plugin.staff().vpnMode(by, m).text);
                }
                return;
            }
            case "unut":
                plugin.vpn().forget();
                plugin.messages().send(s, "vpn.unutuldu");
                return;
            case "bak":
                look(s, name);
                return;
            default:
                plugin.messages().send(s, "komut.kullanim", "kullanim", "/vpn <bak|izin|izinkaldir> <oyuncu>, /vpn mod <engelle|uyar|kapali>, /vpn unut");
        }
    }

    private void status(CommandSender s) {
        Vpn v = plugin.vpn();
        plugin.messages().send(s, "vpn.durum", "mod", plugin.messages().text("vpn.modlar." + plugin.vpnRules().mode.name().toLowerCase(Locale.ENGLISH)), "engel", v.stopped.get(), "uyari", v.warned.get(),
                "sorulan", v.asked.get(), "izinli", v.allowed().size());
        if (!v.problem().isEmpty()) {
            plugin.messages().send(s, "vpn.sorun", "sorun", v.problem());
        }
        List<Vpn.Catch> all = v.catches();
        for (Vpn.Catch c : all.subList(0, Math.min(10, all.size()))) {
            plugin.messages().send(s, "vpn.satir", v.args(c));
        }
    }

    private void look(CommandSender s, String name) {
        Player p = name.isEmpty() ? null : Bukkit.getPlayerExact(name);
        if (name.isEmpty()) {
            plugin.messages().send(s, "komut.kullanim", "kullanim", "/vpn bak <oyuncu>");
            return;
        }
        if (p == null || !plugin.vanish().sees(s, p)) {
            Vpn.Catch c = plugin.vpn().of(name);
            plugin.messages().send(s, c == null ? "komut.oyuncu-yok" : "vpn.satir", c == null ? new Object[]{"oyuncu", name} : plugin.vpn().args(c));
            return;
        }
        InetSocketAddress at = p.getAddress();
        if (at == null || at.getAddress() == null) {
            plugin.messages().send(s, "vpn.bilinmiyor", "oyuncu", p.getName());
            return;
        }
        String shown = p.getName();
        plugin.vpn().look(at.getAddress().getHostAddress(), v -> Sched.later(plugin, () -> {
            if (v == null) {
                plugin.messages().send(s, "vpn.bilinmiyor", "oyuncu", shown);
            } else {
                plugin.messages().send(s, "vpn.sonuc", "oyuncu", shown, "tur", plugin.vpn().kind(v.kind), "saglayici", v.provider.isEmpty() ? "?" : v.provider, "ulke", v.country.isEmpty() ? "?" : v.country,
                        "risk", v.risk < 0 ? "-" : v.risk);
            }
        }, 1));
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command command, String label, String[] a) {
        return complete(s, a);
    }

    List<String> complete(CommandSender s, String[] a) {
        List<String> out = new ArrayList<>();
        if (!s.hasPermission(Vpn.PERMISSION) || a.length == 0) {
            return out;
        }
        String w = a[0].toLowerCase(Locale.ROOT);
        if (a.length == 1) {
            out.addAll(Arrays.asList("menu", "bak", "izin", "izinkaldir", "mod", "unut"));
        } else if (a.length == 2 && w.equals("mod")) {
            out.addAll(Arrays.asList("engelle", "uyar", "kapali"));
        } else if (a.length == 2 && w.equals("izinkaldir")) {
            out.addAll(plugin.vpn().allowed());
        } else if (a.length == 2 && w.equals("izin")) {
            plugin.vpn().catches().forEach(c -> out.add(c.name));
        } else if (a.length == 2 && w.equals("bak")) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (plugin.vanish().sees(s, p)) {
                    out.add(p.getName());
                }
            }
        }
        String typed = a[a.length - 1].toLowerCase(Locale.ROOT);
        out.removeIf(n -> !n.toLowerCase(Locale.ROOT).startsWith(typed));
        return out;
    }
}
