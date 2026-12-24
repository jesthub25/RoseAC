package org.jestron.roseac.gui;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.compat.Compat;
import org.jestron.roseac.compat.Sched;
import org.jestron.roseac.config.Punishments;
import org.jestron.roseac.violation.Ban;
import org.jestron.roseac.violation.Bans;
import org.jestron.roseac.violation.Staff;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** /banlar: yasaklilar kafalariyla, en yeni en onde. */
public final class BansMenu extends Menu {

    private static final int SIZE = 28;

    private final List<Ban> rows;
    private final List<ItemStack> icons;
    private final int page;
    private final int pages;

    private BansMenu(RoseAC plugin, List<Ban> rows, List<ItemStack> icons, int page, int pages, int total) {
        super(plugin, 54, plugin.messages().text("yasak.menu-baslik", "adet", total));
        this.rows = rows;
        this.icons = icons;
        this.page = page;
        this.pages = pages;
    }

    public static void show(RoseAC plugin, Player viewer, int wanted) {
        show(plugin, viewer, wanted, null);
    }

    /** @param from yenilenen menu; bu arada kapatildiysa yeniden acilmaz */
    private static void show(RoseAC plugin, Player viewer, int wanted, Menu from) {
        List<Ban> all = plugin.bans().list();
        int pages = Math.max(1, (all.size() + SIZE - 1) / SIZE), page = Math.max(0, Math.min(wanted, pages - 1));
        List<Ban> rows = new ArrayList<>(all.subList(page * SIZE, Math.min(all.size(), (page + 1) * SIZE)));
        // Cevrimdisi oyuncunun derisi diskten okunur: sunucuyu bekletmesin
        plugin.log().background(() -> {
            List<ItemStack> icons = new ArrayList<>();
            for (Ban b : rows) {
                icons.add(icon(plugin, b));
            }
            Sched.player(plugin, viewer, () -> {
                if (viewer.isOnline() && (from == null || from.getInventory().getViewers().contains(viewer))) {
                    new BansMenu(plugin, rows, icons, page, pages, all.size()).open(viewer);
                }
            });
        });
    }

    private static ItemStack icon(RoseAC plugin, Ban b) {
        String none = plugin.messages().text("yasak.suresiz"), name = plugin.messages().text("yasak.menu-ad", "oyuncu", b.shown());
        List<String> lore = plugin.messages().lines("yasak.menu-oyuncu", "no", b.number(), "yetkili", b.by, "kaynak", b.source, "tarih", Bans.date(b.time),
                "sure", b.until == 0 ? none : Punishments.format(b.length()), "kalan", b.until == 0 ? none : Punishments.format(Math.max(60_000L, b.left(System.currentTimeMillis()))),
                "sebep", b.reason.length() > 40 ? b.reason.substring(0, 40) + "..." : b.reason);
        if (b.address()) {
            return item(Material.IRON_BARS, name, lore);
        }
        try {
            if (b.known()) {
                return head(Bukkit.getOfflinePlayer(UUID.fromString(b.uuid)), name, lore);
            }
        } catch (IllegalArgumentException ignored) {
            // Kimlik bozuk: derisiz kafa
        }
        return item(Material.PLAYER_HEAD, name, lore);
    }

    @Override
    boolean allowed(Player p) {
        return p.hasPermission("roseac.ban");
    }

    @Override
    void draw(Player viewer) {
        frame(6);
        for (int i = 0; i < rows.size(); i++) {
            Ban b = rows.get(i);
            set(10 + i / 7 * 9 + i % 7, icons.get(i), k -> act(viewer, b, k));
        }
        if (rows.isEmpty()) {
            set(22, item(Material.LIME_DYE, text("yasak.menu-bos"), lines("yasak.menu-bos-aciklama")), null);
        }
        if (page > 0) {
            set(48, item(Material.ARROW, text("menu.onceki"), null), k -> show(plugin, viewer, page - 1));
        }
        set(49, item(Material.BARRIER, text("menu.kapat"), null), k -> viewer.closeInventory());
        if (page < pages - 1) {
            set(50, item(Material.ARROW, text("menu.sonraki"), null), k -> show(plugin, viewer, page + 1));
        }
    }

    /** Shift + tik affeder, tik gecmisini yazar. */
    private void act(Player viewer, Ban b, ClickType k) {
        if (!k.isShiftClick()) {
            if (b.address()) {
                Compat.sound(viewer, "block.note_block.bass", 1f, 0.6f);
                return;
            }
            RecordMenu.show(plugin, viewer, b.name, RecordMenu.Tab.BAN);
            return;
        }
        viewer.sendMessage(plugin.staff().unban(new Staff.Actor(viewer), b.number() != 0 ? "#" + b.number() : b.name, "").text);
        show(plugin, viewer, page, this);
    }
}
