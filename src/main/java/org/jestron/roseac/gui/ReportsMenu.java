package org.jestron.roseac.gui;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.compat.Sched;
import org.jestron.roseac.server.Reports;
import org.jestron.roseac.violation.ReportTable;
import org.jestron.roseac.violation.ReportTable.Report;
import org.jestron.roseac.violation.ReportTable.Suspect;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** /rapormenu: raporlanan oyuncular kafalariyla, en cok raporlanan en onde. */
public final class ReportsMenu extends Menu {

    /** Cercevenin icindeki 4 x 7 kafa. */
    private static final int SIZE = 28;

    private final ReportTable.Page page;
    private final List<ItemStack> heads;
    private final boolean newest;
    private final boolean online;

    private ReportsMenu(RoseAC plugin, ReportTable.Page page, List<ItemStack> heads, boolean newest, boolean online) {
        super(plugin, 54, plugin.messages().text("rapormenu.baslik", "adet", page.total));
        this.page = page;
        this.heads = heads;
        this.newest = newest;
        this.online = online;
    }

    public static void show(RoseAC plugin, Player viewer) {
        show(plugin, viewer, 0, false, false);
    }

    /**
     * @param newest true: en yeni rapor onde; false: en cok rapor onde, esitse en yeni
     * @param online yalniz kontrole cekilebilecekler
     */
    static void show(RoseAC plugin, Player viewer, int page, boolean newest, boolean online) {
        plugin.reports().page(page, SIZE, newest, online, p -> {
            if (p == null) {
                plugin.messages().send(viewer, "rapor.hata");
                return;
            }
            // Cevrimdisi oyuncunun adi ve derisi diskten okunur: sunucuyu bekletmesin diye burada hazirlanir
            List<ItemStack> heads = new ArrayList<>();
            for (Suspect s : p.rows) {
                heads.add(icon(plugin, s));
            }
            Sched.player(plugin, viewer, () -> {
                if (viewer.isOnline()) {
                    new ReportsMenu(plugin, p, heads, newest, online).open(viewer);
                }
            });
        });
    }

    static String date(long time) {
        return new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.ROOT).format(new Date(time));
    }

    private static ItemStack icon(RoseAC plugin, Suspect s) {
        UUID id = UUID.fromString(s.id);
        String by = plugin.reports().by(s.id);
        List<String> lore = new ArrayList<>(plugin.messages().lines("rapormenu.oyuncu", "adet", s.count, "kisi", s.people, "tarih", date(s.last),
                "durum", plugin.messages().text(Bukkit.getPlayer(id) == null ? "rapormenu.cevrimdisi" : "rapormenu.cevrimici")));
        if (!by.isEmpty()) {
            lore.add(plugin.messages().text("rapormenu.inceleyen", "yetkili", by));
        }
        for (Report r : Reports.latest(s, 3)) {
            lore.add(plugin.messages().text("rapormenu.sebep", "sebep", r.reason.length() > 40 ? r.reason.substring(0, 40) + "..." : r.reason));
        }
        lore.addAll(plugin.messages().lines("rapormenu.oyuncu-tikla"));
        ItemStack i = head(Bukkit.getOfflinePlayer(id), plugin.messages().text("rapormenu.ad", "oyuncu", s.name), lore);
        i.setAmount(Math.min(64, s.count));
        return i;
    }

    @Override
    boolean allowed(Player p) {
        return p.hasPermission("roseac.rapormenu");
    }

    @Override
    void draw(Player viewer) {
        frame(6);
        for (int i = 0; i < page.rows.size(); i++) {
            Suspect s = page.rows.get(i);
            set(10 + i / 7 * 9 + i % 7, heads.get(i), k -> ReportMenu.show(plugin, viewer, s.id));
        }
        if (page.rows.isEmpty()) {
            set(22, item(Material.LIME_DYE, text(online ? "rapormenu.bos-cevrimici" : "rapormenu.bos"), lines("rapormenu.bos-aciklama")), null);
        }
        set(4, item(Material.HOPPER, text(newest ? "rapormenu.sira-yeni" : "rapormenu.sira-cok"), lines("rapormenu.sira", "suzgec", text(online ? "rapormenu.yalniz-cevrimici" : "rapormenu.herkes"))),
                k -> show(plugin, viewer, 0, k.isRightClick() ? newest : !newest, k.isRightClick() ? !online : online));
        if (page.page > 0) {
            set(48, item(Material.ARROW, text("menu.onceki"), null), k -> show(plugin, viewer, page.page - 1, newest, online));
        }
        set(49, item(Material.BARRIER, text("menu.kapat"), null), k -> viewer.closeInventory());
        if (page.page < page.pages - 1) {
            set(50, item(Material.ARROW, text("menu.sonraki"), null), k -> show(plugin, viewer, page.page + 1, newest, online));
        }
    }
}
