package org.jestron.roseac.gui;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.compat.Compat;
import org.jestron.roseac.config.Punishments;
import org.jestron.roseac.control.Caller;
import org.jestron.roseac.control.Session;
import org.jestron.roseac.data.PlayerData;

import java.util.List;

/** /kontrol: suren kontrolun dugmeleri. */
public final class ControlMenu extends Menu {

    private final Session s;

    private ControlMenu(RoseAC plugin, Session s) {
        super(plugin, 45, plugin.messages().text("kontrol.menu.baslik", "oyuncu", s.name));
        this.s = s;
    }

    public static void show(RoseAC plugin, Player viewer, Session s) {
        new ControlMenu(plugin, s).open(viewer);
    }

    @Override
    boolean allowed(Player p) {
        return p.hasPermission("roseac.kontrol");
    }

    private String key(String k) {
        return "kontrol.menu." + k;
    }

    /** Kontrol bu arada bittiyse ya da baskasina gectiyse hicbir sey yapmaz. */
    private void act(Player viewer, boolean sure, Runnable what) {
        if (plugin.controls().by(viewer) != s) {
            viewer.closeInventory();
        } else if (!sure) {
            Compat.sound(viewer, "block.note_block.bass", 1f, 0.6f);
        } else {
            what.run();
        }
    }

    private void refresh(Player viewer, Runnable what) {
        what.run();
        redraw(viewer);
    }

    @Override
    void draw(Player viewer) {
        frame(5);
        Player p = Bukkit.getPlayer(s.player);
        PlayerData d = p == null ? null : plugin.data(p);
        String code = s.code();
        set(4, head(Bukkit.getOfflinePlayer(s.player), text("rapormenu.ad", "oyuncu", s.name), lines(key("oyuncu"), "durum", s.state(), "yetkili", s.staffName,
                "sure", Punishments.format(System.currentTimeMillis() - s.started), "kod", code == null ? "-" : code)), k -> redraw(viewer));
        set(11, glow(item(Material.LIME_DYE, text(key("temiz")), lines(key("temiz-aciklama")))), k -> act(viewer, k.isShiftClick(), () -> {
            viewer.closeInventory();
            plugin.controls().clean(Caller.of(viewer), s.name, "");
        }));
        boolean waiting = s.waiting();
        set(13, item(Material.PAPER, text(key(waiting ? "kod-geldi" : "kod-iste")), lines(key(waiting ? "kod-geldi-aciklama" : "kod-iste-aciklama"))),
                k -> act(viewer, true, () -> refresh(viewer, () -> plugin.controls().toggleCode(Caller.of(viewer), s.name))));
        set(15, item(Material.CLOCK, text(key("uzat")), lines(key("uzat-aciklama"))), k -> act(viewer, true, () -> refresh(viewer, () -> plugin.controls().extend(Caller.of(viewer), s.name))));
        List<Long> bans = plugin.rules().bans;
        int[] slots = centred(bans.size(), 2);
        for (int i = 0; i < slots.length; i++) {
            long ms = bans.get(i);
            set(slots[i], item(Material.RED_DYE, text(key("yasak"), "sure", Punishments.format(ms)), lines(key("yasak-aciklama"))), k -> act(viewer, k.isShiftClick(), () -> {
                viewer.closeInventory();
                plugin.controls().ban(Caller.of(viewer), s.name, ms, "");
            }));
        }
        set(29, item(Material.OAK_DOOR, text(key("izin"), "durum", text(s.mayLeave() ? "menu.acik" : "menu.kapali")), lines(key("izin-aciklama"))),
                k -> act(viewer, true, () -> refresh(viewer, () -> plugin.controls().toggleLeave(Caller.of(viewer), s.name))));
        if (d != null) {
            set(31, item(Material.WRITABLE_BOOK, text("rapormenu.profil"), lines("rapormenu.profil-aciklama")), k -> ProfileMenu.show(plugin, viewer, d));
        }
        set(33, item(Material.STRUCTURE_VOID, text(key("iptal")), lines(key("iptal-aciklama"))), k -> act(viewer, k.isShiftClick(), () -> {
            viewer.closeInventory();
            plugin.controls().cancel(Caller.of(viewer), s.name);
        }));
        set(40, item(Material.BARRIER, text("menu.kapat"), null), k -> viewer.closeInventory());
    }
}
