package org.jestron.roseac.gui;

import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.check.CheckType;
import org.jestron.roseac.compat.ClientName;
import org.jestron.roseac.config.Punishments;
import org.jestron.roseac.data.PlayerData;
import org.jestron.roseac.violation.Alerts;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/** Tek oyuncunun durumu ve hizli islemler. */
public final class ProfileMenu extends Menu {

    private final PlayerData d;

    private ProfileMenu(RoseAC plugin, PlayerData d) {
        super(plugin, 45, plugin.messages().text("menu.profil", "oyuncu", d.name));
        this.d = d;
    }

    public static void show(RoseAC plugin, Player viewer, PlayerData d) {
        new ProfileMenu(plugin, d).open(viewer);
    }

    @Override
    void draw(Player viewer) {
        frame(5);
        set(4, head(d.player, ChatColor.WHITE + "" + ChatColor.BOLD + d.name, lines("menu.profil-bilgi", "vl", Alerts.number(d.totalVl()),
                "ping", d.ping(), "gercek", Math.round(Math.max(0, d.transactionPing)), "surum", ClientName.of(d.protocol),
                "marka", d.brand == null ? "?" : ChatColor.stripColor(d.brand), "cps", d.combat.cps(),
                "oturum", Punishments.format(System.currentTimeMillis() - d.joined))), k -> redraw(viewer));
        List<CheckType> types = new ArrayList<>(Arrays.asList(CheckType.ALL));
        types.removeIf(t -> d.flags[t.ordinal()] == 0);
        types.sort(Comparator.comparingDouble(t -> -d.vl[t.ordinal()]));
        List<String> lore = new ArrayList<>();
        for (CheckType t : types.subList(0, Math.min(15, types.size()))) {
            lore.add(text("menu.profil-ihlal", "kontrol", t.display(), "vl", Alerts.number(d.vl[t.ordinal()]), "adet", d.flags[t.ordinal()]));
        }
        if (lore.isEmpty()) {
            lore.add(text("menu.profil-ihlal-yok"));
        }
        set(10, item(Material.PAPER, text("menu.profil-ihlal-ad"), lore), k -> redraw(viewer));
        set(11, item(Material.BOOK, text("menu.gecmis-ad"), lines("menu.gecmis")), k -> RecordMenu.show(plugin, viewer, d.name, RecordMenu.Tab.IHLAL));
        set(29, RecordMenu.plain(item(Material.WRITTEN_BOOK, text("menu.sicil-ad"), lines("menu.sicil"))), k -> RecordMenu.show(plugin, viewer, d.name, RecordMenu.Tab.SICIL));
        set(12, item(Material.ENDER_PEARL, text("menu.git-ad"), null), k -> command(viewer, "git " + d.name));
        if (viewer.hasPermission("roseac.admin")) {
            set(13, item(Material.ENDER_EYE, text("menu.izle-ad"), null), k -> command(viewer, "izle " + d.name));
            set(14, item(Material.PACKED_ICE, text("menu.dondur-ad"), null), k -> command(viewer, "dondur " + d.name));
            set(15, item(Material.MILK_BUCKET, text("menu.muaf-ad"), null), k -> command(viewer, "muaf " + d.name + " 10m"));
            set(16, item(Material.SPONGE, text("menu.sifirla-ad"), null), k -> {
                viewer.performCommand("roseac sifirla " + d.name);
                redraw(viewer);
            });
            set(30, item(Material.LEATHER_BOOTS, text("menu.at-ad"), null), k -> ConfirmMenu.show(plugin, viewer, d, "at"));
            set(32, item(material("NETHERITE_AXE", Material.IRON_AXE), text("menu.ban-ad"), null), k -> ConfirmMenu.show(plugin, viewer, d, "ban"));
        }
        if (viewer.hasPermission("roseac.ceza")) {
            set(31, glow(item(Material.ANVIL, text("menu.ceza-ad"), lines("menu.ceza"))), k -> PenaltyMenu.show(plugin, viewer, d.name));
        }
        set(40, item(Material.BARRIER, text("menu.geri"), null), k -> new PlayersMenu(plugin, 0).open(viewer));
    }

    private static void command(Player viewer, String c) {
        viewer.closeInventory();
        viewer.performCommand("roseac " + c);
    }
}
