package org.jestron.roseac.gui;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.config.TicketRules.Topic;
import org.jestron.roseac.server.Support;
import org.jestron.roseac.violation.Tickets.Ticket;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** /destek: konu secimi ve kendi taleplerin; yetkili icin acik taleplerin listesi. */
public final class TicketMenu extends Menu {

    private static final int SIZE = 45;

    /** Yetkili listesi mi. */
    private final boolean staff;
    private int page;

    private TicketMenu(RoseAC plugin, boolean staff, int page) {
        super(plugin, 54, plugin.messages().text(staff ? "destek.menu-liste" : "destek.menu"));
        this.staff = staff;
        this.page = page;
    }

    public static void show(RoseAC plugin, Player p) {
        new TicketMenu(plugin, false, 0).open(p);
    }

    public static void list(RoseAC plugin, Player p, int page) {
        new TicketMenu(plugin, true, page).open(p);
    }

    @Override
    boolean allowed(Player p) {
        return p.hasPermission(Support.STAFF) || !staff && p.hasPermission(Support.PERMISSION);
    }

    @Override
    void draw(Player viewer) {
        if (staff) {
            all(viewer);
        } else {
            topics(viewer);
        }
    }

    private void topics(Player viewer) {
        frame(6);
        set(4, item(rose(), text("destek.menu"), lines("destek.menu-aciklama")), null);
        List<Topic> all = new ArrayList<>(plugin.ticketRules().topics.values());
        for (int from = 0, row = all.size() <= 14 ? 2 : 1; from < all.size() && row < 5; from += 7, row++) {
            List<Topic> part = all.subList(from, Math.min(all.size(), from + 7));
            int[] slots = centred(part.size(), row);
            for (int i = 0; i < part.size(); i++) {
                Topic t = part.get(i);
                set(slots[i], item(material(t.icon.toUpperCase(Locale.ENGLISH), Material.PAPER), text("destek.menu-konu", "konu", t.name), lines("destek.menu-konu-aciklama", "aciklama", t.about)), k -> {
                    viewer.closeInventory();
                    plugin.support().begin(viewer, t);
                });
            }
        }
        List<Ticket> mine = plugin.support().mine(viewer);
        List<String> lore = new ArrayList<>();
        for (Ticket t : mine) {
            lore.addAll(lines("destek.menu-benim-satir", "no", t.id, "konu", plugin.support().topic(t), "ilgilenen", t.owner.isEmpty() ? text("destek.kimse") : t.owner));
        }
        lore.addAll(lines(mine.isEmpty() ? "destek.menu-benim-yok" : "destek.menu-benim-alt"));
        set(47, item(Material.WRITABLE_BOOK, text("destek.menu-benim", "adet", mine.size()), lore), null);
        set(49, item(Material.BARRIER, text("menu.kapat"), null), k -> viewer.closeInventory());
        if (viewer.hasPermission(Support.STAFF)) {
            set(51, item(Material.CHEST, text("destek.menu-hepsi", "adet", plugin.support().visible(viewer).size()), lines("destek.menu-hepsi-aciklama")), k -> list(plugin, viewer, 0));
        }
    }

    private void all(Player viewer) {
        List<Ticket> all = plugin.support().visible(viewer);
        int pages = Math.max(1, (all.size() + SIZE - 1) / SIZE);
        page = Math.max(0, Math.min(page, pages - 1));
        bottom();
        int slot = 0;
        for (Ticket t : all.subList(page * SIZE, Math.min(all.size(), (page + 1) * SIZE))) {
            Topic x = plugin.ticketRules().topics.get(t.topic);
            List<String> lore = new ArrayList<>(lines("destek.menu-talep-aciklama", "oyuncu", t.name, "dogru", text(t.verified() ? "destek.dogru" : "destek.dogru-degil"),
                    "hedef", t.target.isEmpty() ? "-" : t.target, "tarih", new SimpleDateFormat("dd.MM HH:mm", Locale.ROOT).format(new Date(t.time)), "ilgilenen", t.owner.isEmpty() ? text("destek.kimse") : t.owner));
            lore.addAll(MutesMenu.wrapped(plugin, t.text.replaceAll("\\s+", " ")));
            lore.addAll(lines("destek.menu-talep-tikla"));
            set(slot++, item(material(x == null ? "PAPER" : x.icon.toUpperCase(Locale.ENGLISH), Material.PAPER), text("destek.menu-talep", "no", t.id, "konu", plugin.support().topic(t)), lore), k -> {
                if (k.isShiftClick() && k.isRightClick()) {
                    viewer.closeInventory();
                    plugin.support().close(viewer, t, "");
                } else if (k.isRightClick()) {
                    plugin.discord().ticketClaim(t, viewer.getName());
                    redraw(viewer);
                } else {
                    viewer.closeInventory();
                    plugin.support().reply(viewer, t);
                }
            });
        }
        if (all.isEmpty()) {
            set(22, item(Material.LIME_DYE, text("destek.menu-bos"), null), null);
        }
        if (page > 0) {
            set(48, item(Material.ARROW, text("menu.onceki"), null), k -> list(plugin, viewer, page - 1));
        }
        set(49, item(Material.BARRIER, text("menu.kapat"), null), k -> viewer.closeInventory());
        if (page < pages - 1) {
            set(50, item(Material.ARROW, text("menu.sonraki"), null), k -> list(plugin, viewer, page + 1));
        }
    }
}
