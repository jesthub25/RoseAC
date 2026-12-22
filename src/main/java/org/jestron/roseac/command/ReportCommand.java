package org.jestron.roseac.command;

import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.hover.content.Text;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.compat.Compat;
import org.jestron.roseac.server.Reports;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** /rapor oyuncu sebep: oyuncular supheliyi yetkililere bildirir. */
public final class ReportCommand implements CommandExecutor, TabCompleter {

    private final RoseAC plugin;

    public ReportCommand(RoseAC plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender s, Command command, String label, String[] a) {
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
        Player target = Bukkit.getPlayerExact(a[0]);
        if (target == null || !p.canSee(target)) {
            plugin.messages().send(p, "komut.oyuncu-yok", "oyuncu", a[0]);
            return true;
        }
        if (target.equals(p)) {
            plugin.messages().send(p, "komut.kendin");
            return true;
        }
        int wait = plugin.reports().wait(p);
        if (wait > 0) {
            plugin.messages().send(p, "rapor.bekle", "sure", wait);
            return true;
        }
        Reports.Report r = plugin.reports().add(p, target, String.join(" ", Arrays.copyOfRange(a, 1, a.length)));
        plugin.messages().send(p, "rapor.alindi", "oyuncu", r.target);
        TextComponent c = line(plugin, r, "rapor.yetkili");
        for (Player x : Bukkit.getOnlinePlayers()) {
            if (plugin.alerts().enabled(x)) {
                x.spigot().sendMessage(c);
                Compat.sound(x, "block.note_block.bell", 0.7f, 1f);
            }
        }
        plugin.getLogger().info("Rapor #" + r.id + ": " + r.reporter + " -> " + r.target + ": " + r.reason);
        return true;
    }

    /** Tiklayinca raporlanan oyuncuya isinlayan satir. */
    static TextComponent line(RoseAC plugin, Reports.Report r, String key) {
        TextComponent c = new TextComponent(TextComponent.fromLegacyText(plugin.messages().text(key, "no", r.id, "oyuncu", r.target, "raporlayan", r.reporter,
                "sebep", r.reason, "inceleyen", r.by.isEmpty() ? "" : plugin.messages().text("rapor.inceleyen", "yetkili", r.by))));
        c.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, new Text(TextComponent.fromLegacyText(
                plugin.messages().text("rapor.ustune-gelince", "konum", r.place, "olcum", r.facts, "oyuncu", r.target)))));
        c.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/roseac git " + r.target));
        return c;
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command command, String alias, String[] a) {
        if (a.length != 1 || !(s instanceof Player)) {
            return Collections.emptyList();
        }
        List<String> out = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (((Player) s).canSee(p) && !p.equals(s) && p.getName().toLowerCase(Locale.ROOT).startsWith(a[0].toLowerCase(Locale.ROOT))) {
                out.add(p.getName());
            }
        }
        return out;
    }
}
