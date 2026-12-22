package org.jestron.roseac.gui;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.data.PlayerData;

/** Geri alinmasi zor islemlerden once son soru. */
final class ConfirmMenu extends Menu {

    private final PlayerData d;
    private final String command;

    private ConfirmMenu(RoseAC plugin, PlayerData d, String command) {
        super(plugin, 27, plugin.messages().text("menu.onay"));
        this.d = d;
        this.command = command;
    }

    static void show(RoseAC plugin, Player viewer, PlayerData d, String command) {
        new ConfirmMenu(plugin, d, command).open(viewer);
    }

    @Override
    void draw(Player viewer) {
        frame(3);
        String name = text(command.equals("ban") ? "menu.ban-ad" : "menu.at-ad");
        set(4, head(d.player, "\u00a7f\u00a7l" + d.name, lines("menu.onay-bilgi", "oyuncu", d.name, "islem", name)), null);
        set(11, item(material("LIME_CONCRETE", Material.LIME_DYE), text("menu.onayla"), lines("menu.onay-bilgi", "oyuncu", d.name, "islem", name)), k -> {
            viewer.closeInventory();
            viewer.performCommand("roseac " + command + " " + d.name);
        });
        set(15, item(material("RED_CONCRETE", Material.RED_DYE), text("menu.vazgec"), null), k -> ProfileMenu.show(plugin, viewer, d));
    }
}
