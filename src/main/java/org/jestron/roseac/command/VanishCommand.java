package org.jestron.roseac.command;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.gui.VanishMenu;
import org.jestron.roseac.violation.Staff;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** /vanish [ac | kapat | liste | ayar | oyuncu] */
public final class VanishCommand implements TabExecutor {

    private final RoseAC plugin;

    public VanishCommand(RoseAC plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender s, Command command, String label, String[] a) {
        if (!s.hasPermission("roseac.vanish")) {
            plugin.messages().send(s, "komut.izin-yok");
            return true;
        }
        String w = a.length == 0 ? "" : a[0].toLowerCase(Locale.ROOT);
        if (w.equals("liste") || w.equals("list")) {
            List<String> all = plugin.vanish().names();
            plugin.messages().send(s, all.isEmpty() ? "vanish.liste-bos" : "vanish.liste", "adet", all.size(), "oyuncular", String.join(", ", all));
            return true;
        }
        if (Arrays.asList("ayar", "ayarlar", "menu", "menü").contains(w)) {
            if (!s.hasPermission(VanishMenu.PERMISSION)) {
                plugin.messages().send(s, "komut.izin-yok");
            } else if (s instanceof Player) {
                VanishMenu.show(plugin, (Player) s);
            } else {
                plugin.messages().send(s, "komut.yalniz-oyuncu");
            }
            return true;
        }
        Boolean on = Arrays.asList("ac", "aç", "on").contains(w) ? Boolean.TRUE : Arrays.asList("kapat", "off").contains(w) ? Boolean.FALSE : null;
        if (a.length == 0 || on != null) {
            if (s instanceof Player) {
                s.sendMessage(plugin.staff().vanish(new Staff.Actor(s), s.getName(), on).text);
            } else {
                plugin.messages().send(s, "vanish.kullanim");
            }
            return true;
        }
        if (!s.hasPermission("roseac.vanish.baskasi")) {
            plugin.messages().send(s, "komut.izin-yok");
            return true;
        }
        s.sendMessage(plugin.staff().vanish(new Staff.Actor(s), a[0], null).text);
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command command, String label, String[] a) {
        List<String> out = new ArrayList<>();
        if (a.length == 1) {
            out.addAll(Arrays.asList("ac", "kapat", "liste"));
            if (s.hasPermission(VanishMenu.PERMISSION)) {
                out.add("ayar");
            }
            if (s.hasPermission("roseac.vanish.baskasi")) {
                for (Player p : Bukkit.getOnlinePlayers()) {
                    if (p.hasPermission("roseac.vanish") && plugin.vanish().sees(s, p)) {
                        out.add(p.getName());
                    }
                }
            }
            out.removeIf(n -> !n.toLowerCase(Locale.ROOT).startsWith(a[0].toLowerCase(Locale.ROOT)));
        }
        return out;
    }
}
