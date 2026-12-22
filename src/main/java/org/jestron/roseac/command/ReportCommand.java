package org.jestron.roseac.command;

import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.hover.content.Text;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.compat.Compat;
import org.jestron.roseac.compat.Sched;
import org.jestron.roseac.config.Punishments;
import org.jestron.roseac.gui.ReportMenu;
import org.jestron.roseac.gui.ReportsMenu;
import org.jestron.roseac.server.Reports;
import org.jestron.roseac.violation.ReportTable.Report;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** /rapor oyuncu sebep: oyuncular supheliyi yetkililere bildirir. /rapormenu: yetkili raporlara bakar. */
public final class ReportCommand implements TabExecutor {

    private final RoseAC plugin;

    public ReportCommand(RoseAC plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender s, Command command, String label, String[] a) {
        if (command.getName().equals("rapormenu")) {
            return menu(s, a);
        }
        if (!(s instanceof Player)) {
            plugin.messages().send(s, "komut.yalniz-oyuncu");
            return true;
        }
        Player p = (Player) s;
        if (!plugin.settings().reports) {
            plugin.messages().send(p, "rapor.kapali");
            return true;
        }
        if (a.length < 2) {
            plugin.messages().send(p, "rapor.kullanim");
            return true;
        }
        Player online = Bukkit.getPlayerExact(a[0]);
        if (online != null && online.equals(p) || a[0].equalsIgnoreCase(p.getName())) {
            plugin.messages().send(p, "komut.kendin");
            return true;
        }
        // Hileci raporu gorunce cikabilir: az once cikan da raporlanir
        Reports.Target target = online != null ? p.canSee(online) ? plugin.reports().online(online) : null : plugin.reports().gone(a[0]);
        if (target == null) {
            plugin.messages().send(p, "komut.oyuncu-yok", "oyuncu", a[0]);
            return true;
        }
        int wait = plugin.reports().wait(p);
        if (wait > 0) {
            plugin.messages().send(p, "rapor.bekle", "sure", wait);
            return true;
        }
        plugin.reports().add(p, target, String.join(" ", Arrays.copyOfRange(a, 1, a.length)), r -> added(p, target, r));
        return true;
    }

    private void added(Player by, Reports.Target target, Reports.Added a) {
        if (a == null) {
            plugin.messages().send(by, "rapor.hata");
            return;
        }
        if (a.report == null) {
            plugin.messages().send(by, "rapor.zaten", "oyuncu", target.name, "sure", Punishments.format(Math.max(60_000L, a.wait)));
            return;
        }
        Report r = a.report;
        plugin.messages().send(by, "rapor.alindi", "oyuncu", r.target);
        for (Player x : Bukkit.getOnlinePlayers()) {
            if (plugin.alerts().enabled(x)) {
                x.spigot().sendMessage(line(x, r, a.total));
                Sched.player(plugin, x, () -> Compat.sound(x, "block.note_block.bell", 0.7f, 1f));
            }
        }
        plugin.getLogger().info("Rapor: " + r.reporter + " -> " + r.target + ": " + r.reason + " (toplam " + a.total + ")");
    }

    /** Tiklayinca raporlarini acar; menu izni olmayani oyuncunun yanina goturur. */
    private TextComponent line(Player to, Report r, int total) {
        boolean menu = to.hasPermission("roseac.rapormenu");
        TextComponent c = new TextComponent(TextComponent.fromLegacyText(plugin.messages().text("rapor.yetkili", "adet", total, "oyuncu", r.target, "raporlayan", r.reporter, "sebep", r.reason)));
        c.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, new Text(TextComponent.fromLegacyText(
                plugin.messages().text(menu ? "rapor.ustune-gelince-menu" : "rapor.ustune-gelince", "konum", r.place, "olcum", r.facts, "oyuncu", r.target)))));
        c.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, (menu ? "/rapormenu " : "/roseac git ") + r.target));
        return c;
    }

    /** /rapormenu [oyuncu] */
    private boolean menu(CommandSender s, String[] a) {
        if (!s.hasPermission("roseac.rapormenu")) {
            plugin.messages().send(s, "komut.izin-yok");
        } else if (!(s instanceof Player)) {
            plugin.messages().send(s, "komut.yalniz-oyuncu");
        } else if (a.length > 0) {
            ReportMenu.show(plugin, (Player) s, a[0]);
        } else {
            ReportsMenu.show(plugin, (Player) s);
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command command, String alias, String[] a) {
        List<String> out = new ArrayList<>();
        if (command.getName().equals("rapormenu")) {
            if (a.length == 1 && s.hasPermission("roseac.rapormenu")) {
                out.addAll(plugin.reports().names());
                out.removeIf(n -> !n.toLowerCase(Locale.ROOT).startsWith(a[0].toLowerCase(Locale.ROOT)));
            }
            return out;
        }
        if (a.length == 2) {
            out.addAll(plugin.messages().lines("rapor.hazir-sebepler"));
            out.removeIf(n -> !n.toLowerCase(Locale.ROOT).startsWith(a[1].toLowerCase(Locale.ROOT)));
            return out;
        }
        if (a.length != 1 || !(s instanceof Player)) {
            return Collections.emptyList();
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (((Player) s).canSee(p) && !p.equals(s) && p.getName().toLowerCase(Locale.ROOT).startsWith(a[0].toLowerCase(Locale.ROOT))) {
                out.add(p.getName());
            }
        }
        return out;
    }
}
