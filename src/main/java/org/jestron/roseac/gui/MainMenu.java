package org.jestron.roseac.gui;

import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.check.Category;
import org.jestron.roseac.check.CheckType;

import java.util.Locale;

/** /roseac menu */
public final class MainMenu extends Menu {

    public MainMenu(RoseAC plugin) {
        super(plugin, 27, plugin.messages().text("menu.ana"));
    }

    public static void show(RoseAC plugin, Player p) {
        new MainMenu(plugin).open(p);
    }

    @Override
    void draw(Player viewer) {
        int slot = 10;
        for (Category c : Category.values()) {
            int on = 0, all = 0;
            for (CheckType t : CheckType.values()) {
                if (t.category == c) {
                    all++;
                    on += plugin.checks().get(t).enabled ? 1 : 0;
                }
            }
            set(slot++, item(material(c.icon, Material.PAPER), ChatColor.WHITE + "" + ChatColor.BOLD + c.title,
                    lines("menu.kategori-aciklama", "aktif", on, "toplam", all)), k -> new CategoryMenu(plugin, c).open(viewer));
        }
        set(16, item(Material.PLAYER_HEAD, text("menu.oyuncular"), lines("menu.oyuncular-aciklama")), k -> new PlayersMenu(plugin, 0).open(viewer));
        set(22, item(Material.CLOCK, text("menu.durum-ad"), lines("menu.durum", "tps", String.format(Locale.ROOT, "%.1f", plugin.health().tps()),
                "yuk", String.format(Locale.ROOT, "%.2f", plugin.health().load()), "oyuncu", plugin.all().size(),
                "isaret", plugin.violations().total.get(), "ceza", plugin.punisher().total.get())), k -> redraw(viewer));
    }
}
