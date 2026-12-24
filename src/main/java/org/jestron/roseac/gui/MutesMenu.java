package org.jestron.roseac.gui;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.compat.Sched;
import org.jestron.roseac.violation.Ban;
import org.jestron.roseac.violation.Staff;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** /muteler: susturulanlar kafalariyla, en yeni en onde. */
public final class MutesMenu extends Menu {

    static final int SIZE = 28;

    private final List<Ban> rows;
    private final List<ItemStack> icons;
    private final int page;
    private final int pages;

    private MutesMenu(RoseAC plugin, List<Ban> rows, List<ItemStack> icons, int page, int pages, int total) {
        super(plugin, 54, plugin.messages().text("mute.menu-baslik", "adet", total));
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
        List<Ban> all = plugin.mutes().list();
        int pages = Math.max(1, (all.size() + SIZE - 1) / SIZE), page = Math.max(0, Math.min(wanted, pages - 1));
        List<Ban> rows = new ArrayList<>(all.subList(page * SIZE, Math.min(all.size(), (page + 1) * SIZE)));
        // Cevrimdisi oyuncunun derisi diskten okunur: sunucuyu bekletmesin
        plugin.log().background(() -> {
            List<ItemStack> icons = new ArrayList<>();
            for (Ban b : rows) {
                icons.add(skull(b.uuid, plugin.messages().text("mute.menu-ad", "oyuncu", b.name), lore(plugin, b)));
            }
            Sched.player(plugin, viewer, () -> {
                if (viewer.isOnline() && (from == null || from.getInventory().getViewers().contains(viewer))) {
                    new MutesMenu(plugin, rows, icons, page, pages, all.size()).open(viewer);
                }
            });
        });
    }

    private static List<String> lore(RoseAC plugin, Ban b) {
        List<String> lore = new ArrayList<>(plugin.messages().lines("mute.menu-oyuncu", plugin.mutes().args(b)));
        if (!b.message.isEmpty()) {
            lore.addAll(wrapped(plugin, b.message));
        }
        lore.add("");
        lore.addAll(plugin.messages().lines("mute.menu-tikla"));
        return lore;
    }

    /** Cezaya yol acan ileti, satirlara bolunmus. */
    static List<String> wrapped(RoseAC plugin, String text) {
        List<String> out = new ArrayList<>();
        String rest = text.trim();
        while (!rest.isEmpty() && out.size() < 5) {
            int cut = rest.length() <= 40 ? rest.length() : rest.lastIndexOf(' ', 40) > 10 ? rest.lastIndexOf(' ', 40) : 40;
            out.add(plugin.messages().text(out.isEmpty() ? "mute.menu-mesaj" : "mute.menu-mesaj-devam", "mesaj", rest.substring(0, cut).trim()));
            rest = rest.substring(cut).trim();
        }
        return out;
    }

    /** Kimligi bilinmeyen ya da bozuk olan derisiz kafa olur. Arka planda cagrilir. */
    static ItemStack skull(String uuid, String name, List<String> lore) {
        try {
            if (uuid != null && uuid.length() == 36) {
                return head(Bukkit.getOfflinePlayer(UUID.fromString(uuid)), name, lore);
            }
        } catch (IllegalArgumentException ignored) {
            // Asagida
        }
        return item(Material.PLAYER_HEAD, name, lore);
    }

    @Override
    boolean allowed(Player p) {
        return p.hasPermission("roseac.mute");
    }

    @Override
    void draw(Player viewer) {
        frame(6);
        for (int i = 0; i < rows.size(); i++) {
            Ban b = rows.get(i);
            set(10 + i / 7 * 9 + i % 7, icons.get(i), k -> {
                if (k.isShiftClick()) {
                    viewer.sendMessage(plugin.staff().unmute(new Staff.Actor(viewer), b.name, "").text);
                    show(plugin, viewer, page, this);
                } else {
                    MuteHistoryMenu.show(plugin, viewer, b.name, 0);
                }
            });
        }
        if (rows.isEmpty()) {
            set(22, item(Material.LIME_DYE, text("mute.menu-bos"), lines("mute.menu-bos-aciklama")), null);
        }
        if (page > 0) {
            set(48, item(Material.ARROW, text("menu.onceki"), null), k -> show(plugin, viewer, page - 1));
        }
        set(49, item(Material.BARRIER, text("menu.kapat"), null), k -> viewer.closeInventory());
        if (page < pages - 1) {
            set(50, item(Material.ARROW, text("menu.sonraki"), null), k -> show(plugin, viewer, page + 1));
        }
    }
}
