package org.jestron.roseac.gui;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.compat.Sched;
import org.jestron.roseac.violation.Ban;

import java.util.ArrayList;
import java.util.List;

/** /muteler oyuncu: butun susturmalari, yeniden eskiye. */
public final class MuteHistoryMenu extends Menu {

    private final String name;
    private final List<Ban> all;
    private final int page;
    private final int pages;

    private MuteHistoryMenu(RoseAC plugin, String name, List<Ban> all, int page, int pages) {
        super(plugin, 54, plugin.messages().text("mute.gecmis-baslik", "oyuncu", name, "sayfa", page + 1, "sayfalar", pages));
        this.name = name;
        this.all = all;
        this.page = page;
        this.pages = pages;
    }

    public static void show(RoseAC plugin, Player viewer, String name, int page) {
        plugin.mutes().history(name, all -> Sched.later(plugin, () -> Sched.player(plugin, viewer, () -> {
            if (!viewer.isOnline()) {
                return;
            }
            if (all == null || all.isEmpty()) {
                plugin.messages().send(viewer, all == null ? "yasak.okunamadi" : "mute.gecmis-yok", "oyuncu", name);
                return;
            }
            turn(plugin, viewer, all.get(0).name, all, page);
        }), 1));
    }

    private static void turn(RoseAC plugin, Player viewer, String name, List<Ban> all, int page) {
        int pages = Math.max(1, (all.size() + MutesMenu.SIZE - 1) / MutesMenu.SIZE);
        new MuteHistoryMenu(plugin, name, all, Math.max(0, Math.min(page, pages - 1)), pages).open(viewer);
    }

    @Override
    boolean allowed(Player p) {
        return p.hasPermission("roseac.mute");
    }

    @Override
    void draw(Player viewer) {
        frame(6);
        long now = System.currentTimeMillis();
        for (int i = page * MutesMenu.SIZE, slot = 0; i < all.size() && slot < MutesMenu.SIZE; i++, slot++) {
            Ban b = all.get(i);
            boolean on = b.active(now);
            List<String> lore = new ArrayList<>(lines("mute.gecmis-bilgi", plugin.mutes().args(b)));
            if (on) {
                lore.add(text("mute.gecmis-suruyor", plugin.mutes().args(b)));
            } else {
                boolean self = b.removedBy == null || b.removedBy.equals(Ban.SELF);
                lore.add(self ? text("mute.gecmis-doldu") : text("mute.gecmis-kaldirildi", "yetkili", b.removedBy, "nasil", b.removedReason.isEmpty() ? text("yasak.kaldirildi") : b.removedReason));
            }
            if (!b.message.isEmpty()) {
                lore.addAll(MutesMenu.wrapped(plugin, b.message));
            }
            set(10 + slot / 7 * 9 + slot % 7, item(on ? Material.RED_DYE : Material.PAPER, text("mute.gecmis-ad", "sira", all.size() - i, "sebep", b.reason), lore), null);
        }
        if (page > 0) {
            set(48, item(Material.ARROW, text("menu.onceki"), null), k -> turn(plugin, viewer, name, all, page - 1));
        }
        set(49, item(Material.BARRIER, text("menu.geri"), null), k -> MutesMenu.show(plugin, viewer, 0));
        if (page < pages - 1) {
            set(50, item(Material.ARROW, text("menu.sonraki"), null), k -> turn(plugin, viewer, name, all, page + 1));
        }
    }
}
