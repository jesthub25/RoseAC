package org.jestron.roseac.command;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.compat.Compat;
import org.jestron.roseac.compat.Sched;
import org.jestron.roseac.config.Punishments;
import org.jestron.roseac.fight.Fights;
import org.jestron.roseac.violation.Staff;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** /savas [liste | bak | bitir] */
public final class FightCommand implements TabExecutor {

    private final RoseAC plugin;

    public FightCommand(RoseAC plugin) {
        this.plugin = plugin;
    }

    private void say(CommandSender s, String key, Object... args) {
        plugin.messages().send(s, "savas." + key, args);
    }

    @Override
    public boolean onCommand(CommandSender s, Command command, String label, String[] a) {
        run(s, a);
        return true;
    }

    void run(CommandSender s, String[] a) {
        String w = a.length == 0 ? "" : a[0].toLowerCase(Locale.ROOT), name = a.length > 1 ? a[1] : "";
        boolean staff = s.hasPermission(Fights.PERMISSION);
        if (!plugin.fightRules().active) {
            say(s, "kapali");
        } else if (!staff || w.isEmpty() && s instanceof Player) {
            own(s);
        } else if (w.isEmpty() || w.equals("liste")) {
            list(s);
        } else if (w.equals("bak") && !name.isEmpty()) {
            look(s, name);
        } else if (w.equals("bitir") && !name.isEmpty()) {
            s.sendMessage(plugin.staff().peace(new Staff.Actor(s), name).text);
        } else {
            plugin.messages().send(s, "komut.kullanim", "kullanim", "/savas <liste | bak <oyuncu> | bitir <oyuncu|hepsi>>");
        }
    }

    private void own(CommandSender s) {
        Fights.View v = s instanceof Player ? plugin.fights().of(((Player) s).getUniqueId()) : null;
        if (v == null) {
            say(s, "degilsin");
        } else {
            say(s, "sen", "sure", v.left, "rakip", v.rivals);
        }
    }

    private void list(CommandSender s) {
        List<Fights.View> all = plugin.fights().list();
        if (all.isEmpty()) {
            say(s, "liste-bos");
            return;
        }
        say(s, "liste", "adet", all.size());
        for (Fights.View v : all.subList(0, Math.min(20, all.size()))) {
            say(s, "satir", "oyuncu", v.name, "sure", v.left, "rakip", v.rivals);
        }
    }

    private void look(CommandSender s, String name) {
        Player p = Bukkit.getPlayerExact(name);
        UUID id = p != null ? p.getUniqueId() : Compat.cachedId(name);
        if (id == null) {
            plugin.messages().send(s, "komut.oyuncu-yok", "oyuncu", name);
            return;
        }
        OfflinePlayer known = p != null ? p : Bukkit.getOfflinePlayer(id);
        String shown = known.getName() == null ? name : known.getName();
        long memory = plugin.fightRules().memory;
        plugin.log().flights(id.toString(), System.currentTimeMillis() - memory, n -> Sched.later(plugin, () -> {
            Fights.View v = plugin.fights().of(id);
            say(s, "bak", "oyuncu", shown, "adet", n, "gecmis", Punishments.format(memory), "durum",
                    v == null ? plugin.messages().text("savas.bak-yok") : plugin.messages().text("savas.bak-var", "sure", v.left, "rakip", v.rivals));
        }, 1));
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command command, String label, String[] a) {
        return complete(s, a);
    }

    List<String> complete(CommandSender s, String[] a) {
        List<String> out = new ArrayList<>();
        if (!s.hasPermission(Fights.PERMISSION) || a.length == 0) {
            return out;
        }
        String w = a[0].toLowerCase(Locale.ROOT);
        if (a.length == 1) {
            out.addAll(Arrays.asList("liste", "bak", "bitir"));
        } else if (a.length == 2 && w.equals("bitir")) {
            plugin.fights().list().forEach(v -> out.add(v.name));
            out.add("hepsi");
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
