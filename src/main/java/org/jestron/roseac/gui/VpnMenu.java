package org.jestron.roseac.gui;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.compat.Sched;
import org.jestron.roseac.config.VpnRules.Mode;
import org.jestron.roseac.server.Vpn;
import org.jestron.roseac.violation.Staff;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** /vpn: mod, son yakalananlar, tikla izin ver. */
public final class VpnMenu extends Menu {

    private static final int SIZE = 28;

    private final List<Vpn.Catch> rows;
    private final List<ItemStack> icons;

    private VpnMenu(RoseAC plugin, List<Vpn.Catch> rows, List<ItemStack> icons) {
        super(plugin, 54, plugin.messages().text("vpn.menu-baslik"));
        this.rows = rows;
        this.icons = icons;
    }

    public static void show(RoseAC plugin, Player viewer) {
        show(plugin, viewer, null);
    }

    /** @param from yenilenen menu; bu arada kapatildiysa yeniden acilmaz */
    private static void show(RoseAC plugin, Player viewer, Menu from) {
        List<Vpn.Catch> all = plugin.vpn().catches(), rows = all.subList(0, Math.min(SIZE, all.size()));
        // Cevrimdisi oyuncunun derisi diskten okunur: sunucuyu bekletmesin
        plugin.log().background(() -> {
            List<ItemStack> icons = new ArrayList<>();
            for (Vpn.Catch c : rows) {
                boolean free = plugin.vpn().allowed(c.name);
                List<String> lore = new ArrayList<>(plugin.messages().lines("vpn.menu-oyuncu", plugin.vpn().args(c)));
                lore.addAll(plugin.messages().lines(free ? "vpn.menu-izinli" : "vpn.menu-izinsiz"));
                icons.add(MutesMenu.skull(c.uuid, plugin.messages().text(c.stopped ? "vpn.menu-ad-engel" : "vpn.menu-ad-uyari", "oyuncu", c.name), lore));
            }
            Sched.player(plugin, viewer, () -> {
                if (viewer.isOnline() && (from == null || from.getInventory().getViewers().contains(viewer))) {
                    new VpnMenu(plugin, rows, icons).open(viewer);
                }
            });
        });
    }

    @Override
    boolean allowed(Player p) {
        return p.hasPermission(Vpn.PERMISSION);
    }

    @Override
    void draw(Player viewer) {
        frame(6);
        Vpn v = plugin.vpn();
        Mode mode = plugin.vpnRules().mode, next = mode == Mode.ENGELLE ? Mode.UYAR : mode == Mode.UYAR ? Mode.KAPALI : Mode.ENGELLE;
        for (int i = 0; i < rows.size(); i++) {
            Vpn.Catch c = rows.get(i);
            set(10 + i / 7 * 9 + i % 7, icons.get(i), k -> {
                if (k.isShiftClick() && viewer.hasPermission("roseac.izle")) {
                    RecordMenu.show(plugin, viewer, c.name, RecordMenu.Tab.SICIL);
                } else {
                    viewer.sendMessage(plugin.staff().vpn(new Staff.Actor(viewer), c.name, !plugin.vpn().allowed(c.name)).text);
                    show(plugin, viewer, this);
                }
            });
        }
        if (rows.isEmpty()) {
            set(22, item(Material.LIME_DYE, text("vpn.menu-bos"), lines("vpn.menu-bos-aciklama")), null);
        }
        List<String> about = new ArrayList<>(lines("vpn.menu-durum", "engel", v.stopped.get(), "uyari", v.warned.get(), "sorulan", v.asked.get(), "izinli", v.allowed().size()));
        if (!v.problem().isEmpty()) {
            about.addAll(lines("vpn.menu-sorun", "sorun", v.problem()));
        }
        set(4, item(material("SPYGLASS", Material.ENDER_EYE), text("vpn.menu-durum-ad"), about), k -> show(plugin, viewer, this));
        set(48, glow(item(mode == Mode.ENGELLE ? Material.IRON_DOOR : mode == Mode.UYAR ? Material.BELL : Material.GRAY_DYE,
                text("vpn.menu-mod-ad", "mod", text("vpn.modlar." + mode.name().toLowerCase(Locale.ENGLISH))),
                lines("vpn.menu-mod", "sonraki", text("vpn.modlar." + next.name().toLowerCase(Locale.ENGLISH))))), k -> {
            viewer.sendMessage(plugin.staff().vpnMode(new Staff.Actor(viewer), next).text);
            redraw(viewer);
        });
        set(49, item(Material.BARRIER, text("menu.kapat"), null), k -> viewer.closeInventory());
    }
}
