package org.jestron.roseac.gui;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.compat.Sched;
import org.jestron.roseac.violation.Log;

import java.util.ArrayList;
import java.util.List;

/** Yetkilinin son islemleri; tiklayinca islem yaptigi oyuncunun dosyasi acilir. */
public final class DeedsMenu extends Menu {

    private static final int MAX = 280;

    private final String who;
    private final List<Log.Deed> all;
    private int page;

    private DeedsMenu(RoseAC plugin, String who, List<Log.Deed> all) {
        super(plugin, 54, plugin.messages().text("karne.islem-menu", "yetkili", who.equals("CONSOLE") ? "Konsol" : who));
        this.who = who;
        this.all = all;
    }

    public static void show(RoseAC plugin, Player viewer, String who) {
        plugin.log().deeds(who, MAX, all -> Sched.player(plugin, viewer, () -> {
            if (viewer.isOnline()) {
                new DeedsMenu(plugin, who, all).open(viewer);
            }
        }));
    }

    @Override
    boolean allowed(Player p) {
        return p.hasPermission("roseac.karne");
    }

    @Override
    void draw(Player viewer) {
        frame(6);
        int size = MutesMenu.SIZE, pages = Math.max(1, (all.size() + size - 1) / size);
        boolean open = viewer.hasPermission("roseac.izle");
        for (int i = page * size, n = 0; i < all.size() && n < size; i++, n++) {
            Log.Deed d = all.get(i);
            ItemStack icon = RecordMenu.icon(plugin, d.kind, d.reason, d.detail, d.time, d.player, true);
            if (open) {
                ItemMeta m = icon.getItemMeta();
                if (m != null && m.getLore() != null) {
                    List<String> lore = new ArrayList<>(m.getLore());
                    lore.add("");
                    lore.add(text("karne.islem-tikla"));
                    m.setLore(lore);
                    icon.setItemMeta(m);
                }
            }
            set(10 + n / 7 * 9 + n % 7, icon, open ? k -> RecordMenu.show(plugin, viewer, d.player, RecordMenu.Tab.SICIL) : null);
        }
        if (all.isEmpty()) {
            set(22, item(Material.PAPER, text("karne.islem-yok", "yetkili", who), null), null);
        }
        if (page > 0) {
            set(48, item(Material.ARROW, text("menu.onceki"), null), k -> turn(viewer, page - 1));
        }
        set(49, item(Material.BARRIER, text("menu.geri"), null), k -> StaffMenu.show(plugin, viewer, 30, 0));
        if (page < pages - 1) {
            set(50, item(Material.ARROW, text("menu.sonraki"), null), k -> turn(viewer, page + 1));
        }
    }

    private void turn(Player viewer, int to) {
        page = to;
        redraw(viewer);
    }
}
