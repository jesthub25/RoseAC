package org.jestron.roseac.gui;

import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.check.Category;
import org.jestron.roseac.check.CheckType;
import org.jestron.roseac.config.Checks;
import org.jestron.roseac.server.Support;
import org.jestron.roseac.server.Vpn;
import org.jestron.roseac.violation.Staff;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** /roseac menu */
public final class MainMenu extends Menu {

    /** Kategoriler: ortada bosluk, iki yanda ucer. */
    private static final int[] SLOTS = {10, 11, 12, 14, 15, 16};

    public MainMenu(RoseAC plugin) {
        super(plugin, 45, plugin.messages().text("menu.ana"));
    }

    public static void show(RoseAC plugin, Player p) {
        new MainMenu(plugin).open(p);
    }

    @Override
    void draw(Player viewer) {
        Checks active = plugin.checks();
        frame(5);
        set(4, glow(item(rose(), text("logo"), lines("menu.logo-bilgi", "surum", plugin.getDescription().getVersion(), "kontrol", plugin.activeChecks()))), null);
        for (Category c : Category.values()) {
            int on = 0, all = 0;
            for (CheckType t : CheckType.ALL) {
                if (t.category == c) {
                    all++;
                    on += active.get(t).enabled ? 1 : 0;
                }
            }
            set(SLOTS[c.ordinal()], item(material(c.icon, Material.PAPER), ChatColor.WHITE + "" + ChatColor.BOLD + c.title,
                    lines("menu.kategori-aciklama", "aktif", on, "toplam", all)), k -> new CategoryMenu(plugin, c).open(viewer));
        }
        String level = LevelMenu.title(plugin, active.level);
        set(20, glow(item(Material.SHIELD, text("menu.duzey-ad", "duzey", level), lines("menu.duzey", "aciklama", active.about))), k -> LevelMenu.show(plugin, viewer));
        set(22, item(Material.PLAYER_HEAD, text("menu.oyuncular-ad"), lines("menu.oyuncular-aciklama")), k -> new PlayersMenu(plugin, 0).open(viewer));
        set(24, item(Material.CLOCK, text("menu.durum-ad"), lines("menu.durum", "duzey", level, "tps", String.format(Locale.ROOT, "%.1f", plugin.health().tps()),
                "yuk", String.format(Locale.ROOT, "%.2f", plugin.health().load()), "oyuncu", plugin.all().size(),
                "isaret", plugin.violations().total.get(), "ceza", plugin.punisher().total.get())), k -> redraw(viewer));
        set(29, item(Material.PAPER, text("menu.raporlar-ad", "adet", plugin.reports().open()), lines("menu.raporlar")), k -> {
            if (viewer.hasPermission("roseac.rapormenu")) {
                ReportsMenu.show(plugin, viewer);
            } else {
                viewer.closeInventory();
                viewer.performCommand("roseac raporlar");
            }
        });
        if (viewer.hasPermission("roseac.admin")) {
            boolean closed = plugin.gate().closed();
            set(33, item(Material.IRON_DOOR, text("menu.bakim-ad", "durum", text(closed ? "menu.acik" : "menu.kapali")), lines("menu.bakim")), k -> {
                // Yanlis tikla herkes atilmasin
                if (k.isShiftClick()) {
                    viewer.closeInventory();
                    viewer.performCommand("roseac bakim " + (closed ? "kapat" : "ac"));
                }
            });
            List<String> about = new ArrayList<>(Collections.singletonList(plugin.discord().summary()));
            about.addAll(lines("menu.discord"));
            set(30, item(material("CORNFLOWER", Material.LAPIS_LAZULI), text("menu.discord-ad"), about), k -> {
                viewer.closeInventory();
                viewer.performCommand("roseac discord");
            });
        }
        if (viewer.hasPermission("roseac.mute")) {
            set(19, item(Material.FEATHER, text("menu.muteler-ad", "adet", plugin.mutes().list().size()), lines("menu.muteler")), k -> MutesMenu.show(plugin, viewer, 0));
        }
        if (viewer.hasPermission("roseac.sohbet")) {
            set(21, item(Material.WRITABLE_BOOK, text("menu.sohbet-ad", "durum", text(plugin.chatGuard().locked() ? "sohbetkontrol.durum-kilitli" : "sohbetkontrol.durum-acik")), lines("menu.sohbet")), k -> ChatMenu.show(plugin, viewer));
        }
        if (viewer.hasPermission("roseac.karne")) {
            set(23, item(Material.WRITTEN_BOOK, text("menu.karne-ad"), lines("menu.karne")), k -> StaffMenu.show(plugin, viewer, 30, 0));
        }
        if (viewer.hasPermission(Vpn.PERMISSION)) {
            set(25, item(Material.ENDER_EYE, text("menu.vpn-ad", "durum", text("vpn.modlar." + plugin.vpnRules().mode.name().toLowerCase(Locale.ENGLISH))), lines("menu.vpn")), k -> VpnMenu.show(plugin, viewer));
        }
        if (viewer.hasPermission("roseac.ban")) {
            set(28, item(Material.IRON_BARS, text("menu.banlar-ad", "adet", plugin.bans().list().size()), lines("menu.banlar")), k -> BansMenu.show(plugin, viewer, 0));
        }
        if (viewer.hasPermission("roseac.vanish")) {
            boolean on = plugin.vanish().is(viewer);
            set(34, item(material(on ? "ENDER_EYE" : "ENDER_PEARL", Material.ENDER_PEARL), text("menu.vanish-ad", "durum", text(on ? "menu.acik" : "menu.kapali")), lines("menu.vanish")), k -> {
                if (k.isRightClick() && viewer.hasPermission(VanishMenu.PERMISSION)) {
                    VanishMenu.show(plugin, viewer);
                    return;
                }
                viewer.sendMessage(plugin.staff().vanish(new Staff.Actor(viewer), viewer.getName(), null).text);
                redraw(viewer);
            });
        }
        if (viewer.hasPermission("roseac.bildirim")) {
            boolean on = plugin.alerts().enabled(viewer);
            set(31, item(Material.BELL, text("menu.bildirim-ad", "durum", text(on ? "menu.acik" : "menu.kapali")), lines("menu.bildirim")), k -> {
                plugin.alerts().toggle(viewer);
                redraw(viewer);
            });
        }
        if (viewer.hasPermission(Support.STAFF) && plugin.discord().helping()) {
            set(42, item(Material.CHEST, text("destek.menu-hepsi", "adet", plugin.support().visible(viewer).size()), lines("destek.menu-hepsi-aciklama")), k -> TicketMenu.list(plugin, viewer, 0));
        }
        set(32, item(Material.KNOWLEDGE_BOOK, text("menu.yardim-ad"), lines("menu.yardim")), k -> HelpMenu.show(plugin, viewer, null));
        set(40, item(Material.BARRIER, text("menu.kapat"), null), k -> viewer.closeInventory());
    }
}
