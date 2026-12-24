package org.jestron.roseac.gui;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.compat.Compat;
import org.jestron.roseac.compat.Sched;
import org.jestron.roseac.control.Caller;
import org.jestron.roseac.data.PlayerData;
import org.jestron.roseac.server.Reports;
import org.jestron.roseac.violation.Alerts;
import org.jestron.roseac.violation.Log;
import org.jestron.roseac.violation.ReportTable.Report;
import org.jestron.roseac.violation.ReportTable.Suspect;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Tek oyuncunun raporlari: ortadaki kagitta butun sebepler, iki solunda kontrole cekme (spawner). */
public final class ReportMenu extends Menu {

    private static final int PER_PAGE = 10;
    private static final int WIDTH = 42;

    private final Suspect s;
    private final ItemStack skull;
    private final Log.Past past;
    private int page;

    private ReportMenu(RoseAC plugin, Suspect s, ItemStack skull, Log.Past past) {
        super(plugin, 45, plugin.messages().text("rapormenu.detay-baslik", "oyuncu", s.name));
        this.s = s;
        this.skull = skull;
        this.past = past;
    }

    /** @param who oyuncunun kimligi ya da adi; raporu yoksa liste acilir */
    public static void show(RoseAC plugin, Player viewer, String who) {
        plugin.reports().suspect(who, s -> {
            if (s == null) {
                plugin.messages().send(viewer, "rapor.raporu-yok", "oyuncu", who.length() == 36 ? "?" : who);
                ReportsMenu.show(plugin, viewer);
                return;
            }
            ItemStack skull = head(Bukkit.getOfflinePlayer(UUID.fromString(s.id)), plugin.messages().text("rapormenu.ad", "oyuncu", s.name), null);
            plugin.log().past(s.id, past -> Sched.player(plugin, viewer, () -> {
                if (viewer.isOnline()) {
                    new ReportMenu(plugin, s, skull, past).open(viewer);
                }
            }));
        });
    }

    @Override
    boolean allowed(Player p) {
        return p.hasPermission("roseac.rapormenu");
    }

    /** Uzun sebep kelime ortasindan bolunmeden satirlara ayrilir. */
    static List<String> wrap(String text, int width) {
        List<String> out = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String w : text.split(" ")) {
            while (w.length() > width) {
                if (line.length() > 0) {
                    out.add(line.toString());
                    line.setLength(0);
                }
                out.add(w.substring(0, width));
                w = w.substring(width);
            }
            if (line.length() > 0 && line.length() + 1 + w.length() > width) {
                out.add(line.toString());
                line.setLength(0);
            }
            line.append(line.length() == 0 ? "" : " ").append(w);
        }
        if (line.length() > 0) {
            out.add(line.toString());
        }
        return out;
    }

    private List<String> paper() {
        int pages = (s.reports.size() + PER_PAGE - 1) / PER_PAGE;
        List<String> lore = new ArrayList<>();
        for (int i = page * PER_PAGE; i < Math.min(s.reports.size(), (page + 1) * PER_PAGE); i++) {
            Report r = s.reports.get(i);
            List<String> parts = wrap(r.reason, WIDTH);
            lore.add(text("rapormenu.rapor", "no", s.reports.size() - i, "sebep", parts.isEmpty() ? "-" : parts.get(0)));
            for (int k = 1; k < parts.size(); k++) {
                lore.add(text("rapormenu.rapor-devam", "sebep", parts.get(k)));
            }
            lore.add(text("rapormenu.rapor-kim", "raporlayan", r.reporter, "tarih", ReportsMenu.date(r.time), "konum", r.place));
        }
        if (pages > 1) {
            lore.addAll(lines("rapormenu.sayfa", "sayfa", page + 1, "toplam", pages));
        }
        return lore;
    }

    private Player online() {
        return Bukkit.getPlayer(UUID.fromString(s.id));
    }

    /** 1.20.5'ten beri canavar dogurucunun altina oyunun kendi aciklamasi eklenir; hepsi gizlenir. */
    private static ItemStack plain(ItemStack i) {
        ItemMeta m = i.getItemMeta();
        if (m != null) {
            m.addItemFlags(ItemFlag.values());
            i.setItemMeta(m);
        }
        return i;
    }

    @Override
    void draw(Player viewer) {
        frame(5);
        Player p = online();
        PlayerData d = p == null ? null : plugin.data(p);
        ItemStack top = skull.clone();
        ItemMeta m = top.getItemMeta();
        if (m != null) {
            List<String> lore = new ArrayList<>(lines("rapormenu.ozet", "adet", s.count, "kisi", s.people, "tarih", ReportsMenu.date(s.last),
                    "durum", text(p == null ? "rapormenu.cevrimdisi" : "rapormenu.cevrimici")));
            if (d != null) {
                lore.addAll(lines("rapormenu.canli", "vl", Alerts.number(d.totalVl()), "ping", d.ping()));
            }
            if (past.controls > 0) {
                lore.addAll(lines("rapormenu.onceki-kontrol", "adet", past.controls, "tarih", ReportsMenu.date(past.time), "sonuc", past.result));
            }
            String by = plugin.reports().by(s.id);
            if (!by.isEmpty()) {
                lore.add(text("rapormenu.inceleyen", "yetkili", by));
            }
            m.setLore(lore);
            top.setItemMeta(m);
        }
        set(4, top, k -> show(plugin, viewer, s.id));
        int pages = (s.reports.size() + PER_PAGE - 1) / PER_PAGE;
        set(22, item(Material.PAPER, text("rapormenu.kagit", "adet", s.count), paper()), k -> {
            page = Math.floorMod(page + (k.isRightClick() ? -1 : 1), pages);
            redraw(viewer);
        });
        if (viewer.hasPermission("roseac.kontrol")) {
            boolean ready = p != null && plugin.controls().areas().ready();
            set(20, plain(item(Material.SPAWNER, text("rapormenu.kontrol"), lines(p == null ? "rapormenu.kontrol-cevrimdisi" : ready ? "rapormenu.kontrol-hazir" : "rapormenu.kontrol-alan-yok"))), k -> {
                if (online() == null) {
                    Compat.sound(viewer, "block.note_block.bass", 1f, 0.6f);
                    redraw(viewer);
                    return;
                }
                viewer.closeInventory();
                plugin.controls().pull(Caller.of(viewer), s.name);
            });
        }
        if (d != null && viewer.hasPermission("roseac.izle")) {
            set(24, item(Material.WRITABLE_BOOK, text("rapormenu.profil"), lines("rapormenu.profil-aciklama")), k -> ProfileMenu.show(plugin, viewer, d));
            set(31, item(Material.ENDER_PEARL, text("menu.git-ad"), null), k -> command(viewer, "roseac git " + s.name));
        } else if (viewer.hasPermission("roseac.izle")) {
            set(24, item(Material.BOOK, text("menu.gecmis-ad"), lines("rapormenu.gecmis-aciklama")), k -> RecordMenu.show(plugin, viewer, s.name, RecordMenu.Tab.IHLAL));
        }
        // Yanlis tikla silinmesin
        set(30, item(Material.LIME_DYE, text("rapormenu.hakli"), lines("rapormenu.hakli-aciklama")), k -> close(viewer, k.isShiftClick(), Reports.End.HAKLI));
        set(32, item(Material.GRAY_DYE, text("rapormenu.asilsiz"), lines("rapormenu.asilsiz-aciklama")), k -> close(viewer, k.isShiftClick(), Reports.End.ASILSIZ));
        set(40, item(Material.BARRIER, text("menu.geri"), null), k -> ReportsMenu.show(plugin, viewer));
    }

    private void close(Player viewer, boolean sure, Reports.End end) {
        if (!sure) {
            Compat.sound(viewer, "block.note_block.bass", 1f, 0.6f);
            return;
        }
        plugin.reports().close(s.id, end, viewer.getName(), x -> {
            if (x != null) {
                plugin.messages().send(viewer, "rapor.kapatildi", "oyuncu", s.name, "adet", x.count);
            }
            ReportsMenu.show(plugin, viewer);
        });
    }

    private static void command(Player viewer, String c) {
        viewer.closeInventory();
        viewer.performCommand(c);
    }
}
