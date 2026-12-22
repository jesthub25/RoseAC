package org.jestron.roseac.gui;

import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.compat.ClientName;
import org.jestron.roseac.data.PlayerData;
import org.jestron.roseac.violation.Alerts;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Cevrimici oyuncular, en yuksek ihlal en onde. */
final class PlayersMenu extends Menu {

    private final int page;

    PlayersMenu(RoseAC plugin, int page) {
        super(plugin, 54, plugin.messages().text("menu.oyuncular"));
        this.page = page;
    }

    @Override
    void draw(Player viewer) {
        List<PlayerData> all = new ArrayList<>(plugin.all());
        all.sort(Comparator.comparingDouble((PlayerData d) -> -d.totalVl()).thenComparing(d -> d.name));
        for (int i = page * 45, slot = 0; i < all.size() && slot < 45; i++, slot++) {
            PlayerData d = all.get(i);
            set(slot, head(d.player, ChatColor.WHITE + d.name, lines("menu.oyuncu", "vl", Alerts.number(d.totalVl()), "ping", d.ping(),
                    "gercek", Math.round(Math.max(0, d.transactionPing)), "surum", ClientName.of(d.protocol))), k -> ProfileMenu.show(plugin, viewer, d));
        }
        bottom();
        if (page > 0) {
            set(45, item(Material.ARROW, text("menu.onceki"), null), k -> new PlayersMenu(plugin, page - 1).open(viewer));
        }
        set(49, item(Material.BARRIER, text("menu.geri"), null), k -> new MainMenu(plugin).open(viewer));
        if (all.size() > (page + 1) * 45) {
            set(53, item(Material.ARROW, text("menu.sonraki"), null), k -> new PlayersMenu(plugin, page + 1).open(viewer));
        }
    }
}
