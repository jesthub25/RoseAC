package org.jestron.roseac.gui;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.compat.Compat;
import org.jestron.roseac.config.ChatRules;
import org.jestron.roseac.violation.Staff;

import java.util.ArrayList;
import java.util.List;

/** /sohbet: kilit, yavas mod, temizleme ve filtreler. */
public final class ChatMenu extends Menu {

    private static final int[] SPEEDS = {0, 3, 5, 10, 30, 60};

    private ChatMenu(RoseAC plugin) {
        super(plugin, 45, plugin.messages().text("sohbetkontrol.menu-baslik"));
    }

    public static void show(RoseAC plugin, Player p) {
        new ChatMenu(plugin).open(p);
    }

    @Override
    boolean allowed(Player p) {
        return p.hasPermission("roseac.sohbet");
    }

    private String state(boolean on) {
        return text(on ? "menu.acik" : "menu.kapali");
    }

    @Override
    void draw(Player viewer) {
        ChatRules r = plugin.chatRules();
        frame(5);
        boolean locked = plugin.chatGuard().locked();
        int slow = plugin.chatGuard().slow();
        ItemStack lock = item(locked ? Material.IRON_DOOR : Material.OAK_DOOR, text("sohbetkontrol.menu-kilit", "durum", text(locked ? "sohbetkontrol.durum-kilitli" : "sohbetkontrol.durum-acik")), lines("sohbetkontrol.menu-kilit-aciklama"));
        set(11, locked ? glow(lock) : lock, k -> act(viewer, plugin.staff().lockChat(new Staff.Actor(viewer), !plugin.chatGuard().locked())));
        ItemStack speed = item(Material.CLOCK, text("sohbetkontrol.menu-yavas", "durum", slow == 0 ? state(false) : text("sohbetkontrol.durum-saniye", "sure", slow)), lines("sohbetkontrol.menu-yavas-aciklama"));
        set(13, slow > 0 ? glow(speed) : speed, k -> act(viewer, plugin.staff().slowChat(new Staff.Actor(viewer), k.isRightClick() ? 0 : next(plugin.chatGuard().slow()))));
        set(15, item(Material.SPONGE, text("sohbetkontrol.menu-temizle"), lines("sohbetkontrol.menu-temizle-aciklama")), k -> {
            // Yanlis tikla herkesin sohbeti gitmesin
            if (k.isShiftClick()) {
                act(viewer, plugin.staff().clearChat(new Staff.Actor(viewer)));
            }
        });
        toggle(viewer, 19, Material.PAPER, "sohbetkontrol.menu-kufur", "kufur", "aktif", r.swears);
        toggle(viewer, 20, Material.SPIDER_EYE, "sohbetkontrol.menu-gizlenmis", "kufur", "gizlenmis", r.hidden);
        toggle(viewer, 21, Material.OAK_SIGN, "sohbetkontrol.menu-reklam", "reklam", "aktif", r.ads);
        toggle(viewer, 22, Material.STRING, "sohbetkontrol.menu-spam", "spam", "aktif", r.spam);
        toggle(viewer, 23, Material.BELL, "sohbetkontrol.menu-buyuk-harf", "buyuk-harf", "aktif", r.caps > 0);
        toggle(viewer, 24, Material.WRITABLE_BOOK, "sohbetkontrol.menu-tabela", "kufur", "tabela-kitap", r.swearWriting);
        toggle(viewer, 25, Material.ENDER_EYE, "sohbetkontrol.menu-yapay-zeka", "yapay-zeka", "aktif", r.judge);
        if (viewer.hasPermission("roseac.mute")) {
            set(31, item(Material.PLAYER_HEAD, text("menu.muteler-ad", "adet", plugin.mutes().list().size()), lines("menu.muteler")), k -> MutesMenu.show(plugin, viewer, 0));
        }
        set(40, item(Material.BARRIER, text(viewer.hasPermission("roseac.izle") ? "menu.geri" : "menu.kapat"), null), k -> {
            if (viewer.hasPermission("roseac.izle")) {
                MainMenu.show(plugin, viewer);
            } else {
                viewer.closeInventory();
            }
        });
    }

    static int next(int slow) {
        for (int s : SPEEDS) {
            if (s > slow) {
                return s;
            }
        }
        return 0;
    }

    private void act(Player viewer, Staff.Result r) {
        if (!r.ok) {
            viewer.sendMessage(r.text);
        }
        Compat.sound(viewer, "ui.button.click", 0.7f, 1f);
        redraw(viewer);
    }

    private void toggle(Player viewer, int slot, Material icon, String key, String section, String setting, boolean on) {
        List<String> lore = new ArrayList<>(lines(key + "-aciklama"));
        lore.add("");
        lore.add(text(on ? "sohbetkontrol.tikla-kapat" : "sohbetkontrol.tikla-ac"));
        ItemStack i = item(icon, text(key, "durum", state(on)), lore);
        set(slot, on ? glow(i) : i, k -> {
            if (!on && section.equals("yapay-zeka") && !plugin.chatRules().hasKey) {
                plugin.messages().send(viewer, "sohbetkontrol.anahtar-yok");
                Compat.sound(viewer, "block.note_block.bass", 1f, 0.6f);
                return;
            }
            if (plugin.saveChat(section, setting, String.valueOf(!on))) {
                plugin.getLogger().info(viewer.getName() + ": sohbet.yml > " + section + "." + setting + " = " + !on);
                Compat.sound(viewer, "ui.button.click", 0.7f, on ? 0.9f : 1.3f);
            } else {
                plugin.messages().send(viewer, "vanishmenu.yazilamadi");
            }
            redraw(viewer);
        });
    }
}
