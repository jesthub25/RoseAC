package org.jestron.roseac.gui;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.command.ToolCommand;
import org.jestron.roseac.compat.Sched;
import org.jestron.roseac.violation.Limits;
import org.jestron.roseac.violation.Log;

import java.util.ArrayList;
import java.util.List;

/** /yetkilikontrol: her yetkilinin yaptiklari ve oyun suresi. */
public final class StaffMenu extends Menu {

    private static final int[] SPANS = {7, 30, 0};

    private final List<Log.Card> rows;
    private final List<ItemStack> icons;
    /** Gun; 0 = hepsi. */
    private final int days;
    private final int page;
    private final int pages;

    private StaffMenu(RoseAC plugin, List<Log.Card> rows, List<ItemStack> icons, int days, int page, int pages) {
        super(plugin, 54, plugin.messages().text("karne.menu-baslik"));
        this.rows = rows;
        this.icons = icons;
        this.days = days;
        this.page = page;
        this.pages = pages;
    }

    public static void show(RoseAC plugin, Player viewer, int days, int wanted) {
        if (!plugin.log().database()) {
            plugin.messages().send(viewer, "komut.kayit-kapali");
            return;
        }
        plugin.log().cards(days == 0 ? 0 : System.currentTimeMillis() - days * 86_400_000L, found -> {
            List<Log.Card> all = found == null ? new ArrayList<>() : found;
            int size = MutesMenu.SIZE, pages = Math.max(1, (all.size() + size - 1) / size), page = Math.max(0, Math.min(wanted, pages - 1));
            List<Log.Card> rows = all.subList(page * size, Math.min(all.size(), (page + 1) * size));
            List<ItemStack> icons = new ArrayList<>();
            for (Log.Card c : rows) {
                String name = plugin.messages().text("karne.menu-ad", ToolCommand.args(c));
                List<String> lore = new ArrayList<>(plugin.messages().lines("karne.menu-bilgi", ToolCommand.args(c)));
                String used = plugin.limits().usage(c.name);
                if (!used.isEmpty()) {
                    lore.addAll(plugin.messages().lines("sinir.menu", "sinir", used));
                }
                icons.add(c.name.equals("CONSOLE") ? item(Material.COMMAND_BLOCK, name, lore) : MutesMenu.skull(c.uuid, name, lore));
            }
            Sched.player(plugin, viewer, () -> {
                if (viewer.isOnline()) {
                    new StaffMenu(plugin, rows, icons, days, page, pages).open(viewer);
                }
            });
        });
    }

    @Override
    boolean allowed(Player p) {
        return p.hasPermission("roseac.karne");
    }

    @Override
    void draw(Player viewer) {
        frame(6);
        for (int i = 0; i < rows.size(); i++) {
            String name = rows.get(i).name;
            set(10 + i / 7 * 9 + i % 7, icons.get(i), k -> {
                if (k.isShiftClick() && viewer.hasPermission(Limits.EXEMPT)) {
                    ToolCommand.reset(plugin, viewer, name);
                    show(plugin, viewer, days, page);
                } else {
                    DeedsMenu.show(plugin, viewer, name);
                }
            });
        }
        if (rows.isEmpty()) {
            set(22, item(Material.PAPER, text("karne.bos"), null), null);
        }
        int at = days == 7 ? 0 : days == 30 ? 1 : 2, next = SPANS[(at + 1) % SPANS.length];
        set(47, glow(item(Material.CLOCK, text("karne.menu-sure", "sure", days == 0 ? text("karne.hepsi") : text("karne.son-gun", "gun", days)), lines("karne.menu-sure-aciklama"))), k -> show(plugin, viewer, next, 0));
        if (page > 0) {
            set(48, item(Material.ARROW, text("menu.onceki"), null), k -> show(plugin, viewer, days, page - 1));
        }
        set(49, item(Material.BARRIER, text("menu.kapat"), null), k -> viewer.closeInventory());
        if (page < pages - 1) {
            set(50, item(Material.ARROW, text("menu.sonraki"), null), k -> show(plugin, viewer, days, page + 1));
        }
    }
}
