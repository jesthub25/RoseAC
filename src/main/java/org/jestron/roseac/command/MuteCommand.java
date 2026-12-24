package org.jestron.roseac.command;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.compat.Sched;
import org.jestron.roseac.gui.MuteHistoryMenu;
import org.jestron.roseac.gui.MutesMenu;
import org.jestron.roseac.violation.Ban;
import org.jestron.roseac.violation.Staff;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** /mute, /unmute, /mutesebep ve /muteler. */
public final class MuteCommand implements TabExecutor {

    private static final int PAGE = 15;

    private final RoseAC plugin;

    public MuteCommand(RoseAC plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender s, Command command, String label, String[] a) {
        if (!s.hasPermission("roseac.mute")) {
            plugin.messages().send(s, "komut.izin-yok");
            return true;
        }
        run(s, command.getName().toLowerCase(Locale.ROOT), a);
        return true;
    }

    /** /roseac mute, unmute, mutesebep ve muteler de buraya gelir. */
    void run(CommandSender s, String what, String[] a) {
        if (what.equals("muteler")) {
            // MutePlugin'deki yazim: /muteler gui <oyuncu>
            String[] rest = a.length > 0 && a[0].equalsIgnoreCase("gui") ? Arrays.copyOfRange(a, 1, a.length) : a;
            if (rest.length == 0 || rest[0].matches("\\d{1,4}")) {
                list(s, rest.length == 0 ? 1 : Math.max(1, Integer.parseInt(rest[0])));
            } else {
                history(s, rest[0]);
            }
        } else if (a.length == 0) {
            plugin.messages().send(s, what.equals("mute") ? "mute.kullanim-mute" : what.equals("unmute") ? "mute.kullanim-unmute" : "mute.kullanim-mutesebep");
        } else if (what.equals("mutesebep")) {
            info(s, a[0]);
        } else if (what.equals("unmute")) {
            s.sendMessage(plugin.staff().unmute(new Staff.Actor(s), a[0], String.join(" ", Arrays.copyOfRange(a, 1, a.length))).text.split("\n"));
        } else {
            BanCommand.Terms t = BanCommand.terms(a, 1, plugin.chatRules().fallback);
            if (t.ms < 0) {
                plugin.messages().send(s, "mute.sure-anlasilmadi", "sure", a[1]);
            } else if (plugin.chatRules().needReason && t.reason.trim().isEmpty()) {
                plugin.messages().send(s, "yasak.sebep-yaz");
            } else {
                String why = t.reason.trim().isEmpty() ? plugin.messages().plain("mute.varsayilan-sebep") : t.reason;
                s.sendMessage(plugin.staff().mute(new Staff.Actor(s), a[0], t.ms, why).text.split("\n"));
            }
        }
    }

    private void info(CommandSender s, String name) {
        Ban b = plugin.mutes().of(name);
        if (b == null) {
            plugin.messages().send(s, "mute.susturulu-degil", "oyuncu", name);
            return;
        }
        plugin.messages().send(s, "mute.bilgi", plugin.mutes().args(b));
        if (!b.message.isEmpty()) {
            plugin.messages().send(s, "mute.bilgi-mesaj", "mesaj", b.message);
        }
    }

    private void list(CommandSender s, int page) {
        if (s instanceof Player) {
            MutesMenu.show(plugin, (Player) s, page - 1);
            return;
        }
        List<Ban> all = plugin.mutes().list();
        if (all.isEmpty()) {
            plugin.messages().send(s, "mute.liste-bos");
            return;
        }
        int pages = (all.size() + PAGE - 1) / PAGE, now = Math.min(page, pages);
        plugin.messages().send(s, "mute.liste-baslik", "adet", all.size(), "sayfa", now, "sayfalar", pages);
        for (Ban b : all.subList((now - 1) * PAGE, Math.min(all.size(), now * PAGE))) {
            plugin.messages().send(s, "mute.liste-satir", plugin.mutes().args(b));
        }
    }

    private void history(CommandSender s, String name) {
        if (s instanceof Player) {
            MuteHistoryMenu.show(plugin, (Player) s, name, 0);
            return;
        }
        plugin.mutes().history(name, all -> Sched.later(plugin, () -> {
            if (all == null || all.isEmpty()) {
                plugin.messages().send(s, all == null ? "yasak.okunamadi" : "mute.gecmis-yok", "oyuncu", name);
                return;
            }
            for (Ban b : all) {
                plugin.messages().send(s, "mute.liste-satir", plugin.mutes().args(b));
            }
        }, 1));
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command command, String label, String[] a) {
        return s.hasPermission("roseac.mute") ? complete(s, command.getName().toLowerCase(Locale.ROOT), a) : new ArrayList<>();
    }

    List<String> complete(CommandSender s, String what, String[] a) {
        List<String> out = new ArrayList<>();
        if (a.length == 1) {
            if (!what.equals("mute")) {
                plugin.mutes().list().forEach(b -> out.add(b.name));
            }
            if (what.equals("mute") || what.equals("muteler")) {
                for (Player p : Bukkit.getOnlinePlayers()) {
                    if (plugin.vanish().sees(s, p) && !out.contains(p.getName())) {
                        out.add(p.getName());
                    }
                }
            }
        } else if (a.length == 2 && what.equals("mute")) {
            out.addAll(Arrays.asList("10m", "30m", "1h", "6h", "12h", "1d", "3d", "7d", "0"));
        } else if (a.length == 3 && what.equals("mute")) {
            out.addAll(plugin.messages().lines("mute.hazir-sebepler"));
        }
        String typed = a.length == 0 ? "" : a[a.length - 1].toLowerCase(Locale.ROOT);
        out.removeIf(n -> !n.toLowerCase(Locale.ROOT).startsWith(typed));
        return out.size() > 100 ? new ArrayList<>(out.subList(0, 100)) : out;
    }
}
