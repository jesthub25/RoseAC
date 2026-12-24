package org.jestron.roseac.gui;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.compat.Compat;
import org.jestron.roseac.vanish.VanishOption;
import org.jestron.roseac.violation.Staff;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** /v ayar: gizliyken neyin yasak oldugu tek tikla degisir ve vanish.yml'e yazilir. */
public final class VanishMenu extends Menu {

    /** Simgeler; durum rengi hemen altindadir. */
    private static final int[] SLOTS = {10, 11, 12, 13, 14, 15, 16, 28, 29, 30, 31, 32, 33, 34};

    public static final String PERMISSION = "roseac.vanish.ayar";

    private VanishMenu(RoseAC plugin) {
        super(plugin, 54, plugin.messages().text("vanishmenu.baslik"));
    }

    public static void show(RoseAC plugin, Player p) {
        new VanishMenu(plugin).open(p);
    }

    @Override
    boolean allowed(Player p) {
        return p.hasPermission(PERMISSION);
    }

    private String state(VanishOption o, boolean on) {
        return text(o.ban ? on ? "vanishmenu.serbest" : "vanishmenu.yasak" : on ? "vanishmenu.acik" : "vanishmenu.kapali");
    }

    @Override
    void draw(Player viewer) {
        frame(6);
        set(4, glow(item(Material.ENDER_EYE, text("vanishmenu.bilgi-ad"), lines("vanishmenu.bilgi"))), null);
        for (VanishOption o : VanishOption.values()) {
            boolean on = plugin.vanishRules().get(o);
            int slot = SLOTS[o.ordinal()];
            String name = text("vanishmenu.ad", "ad", text("vanishmenu.adlar." + o.key), "durum", state(o, on));
            List<String> lore = new ArrayList<>(lines("vanishmenu.aciklamalar." + o.key));
            lore.add("");
            lore.add(text(o.ban ? on ? "vanishmenu.tikla-yasakla" : "vanishmenu.tikla-serbest" : on ? "vanishmenu.tikla-kapat" : "vanishmenu.tikla-ac"));
            ItemStack icon = item(material(o.icon, Material.PAPER), name, lore);
            set(slot, on ? glow(icon) : icon, k -> change(viewer, Collections.singletonMap(o, !on), o));
            set(slot + 9, item(on ? Material.LIME_DYE : o.ban ? Material.RED_DYE : Material.GRAY_DYE, name, lore), k -> change(viewer, Collections.singletonMap(o, !on), o));
        }
        set(47, item(Material.RED_CONCRETE, text("vanishmenu.hepsi-yasak"), lines("vanishmenu.hepsi-yasak-aciklama")), k -> all(viewer, false));
        set(48, item(Material.LIME_CONCRETE, text("vanishmenu.hepsi-serbest"), lines("vanishmenu.hepsi-serbest-aciklama")), k -> {
            // Yanlis tikla butun yasaklar kalkmasin
            if (k.isShiftClick()) {
                all(viewer, true);
            }
        });
        set(49, item(Material.BARRIER, text("menu.geri"), null), k -> {
            if (viewer.hasPermission("roseac.izle")) {
                MainMenu.show(plugin, viewer);
            } else {
                viewer.closeInventory();
            }
        });
        if (viewer.hasPermission("roseac.vanish")) {
            boolean hidden = plugin.vanish().is(viewer);
            set(51, item(hidden ? Material.ENDER_EYE : Material.ENDER_PEARL, text("menu.vanish-ad", "durum", text(hidden ? "menu.acik" : "menu.kapali")), lines("vanishmenu.kendin")), k -> {
                viewer.sendMessage(plugin.staff().vanish(new Staff.Actor(viewer), viewer.getName(), null).text);
                redraw(viewer);
            });
        }
    }

    private void all(Player viewer, boolean free) {
        Map<VanishOption, Boolean> m = new EnumMap<>(VanishOption.class);
        for (VanishOption o : VanishOption.values()) {
            if (o.ban) {
                m.put(o, free);
            }
        }
        change(viewer, m, null);
    }

    /** @param one tek ayar degistiyse o, hepsiyse null */
    private void change(Player viewer, Map<VanishOption, Boolean> values, VanishOption one) {
        // Menusu acikken baskasi degistirdiyse yalniz ekran yenilenir: gorulen degerin tersi yazilmaz
        boolean different = values.entrySet().stream().anyMatch(e -> plugin.vanishRules().get(e.getKey()) != e.getValue());
        if (different) {
            if (!plugin.saveVanish(values)) {
                plugin.messages().send(viewer, "vanishmenu.yazilamadi");
                Compat.sound(viewer, "block.note_block.bass", 1f, 0.6f);
                redraw(viewer);
                return;
            }
            boolean free = values.values().iterator().next();
            String text = one == null ? text(free ? "vanishmenu.haber-hepsi-serbest" : "vanishmenu.haber-hepsi-yasak", "yetkili", viewer.getName())
                    : text("vanishmenu.haber", "yetkili", viewer.getName(), "ad", text("vanishmenu.adlar." + one.key), "durum", state(one, free));
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.equals(viewer) || p.hasPermission("roseac.vanish")) {
                    p.sendMessage(text);
                }
            }
            plugin.getLogger().info(ChatColor.stripColor(text));
            Compat.sound(viewer, "ui.button.click", 0.7f, free ? 1.3f : 0.9f);
        }
        redraw(viewer);
    }
}
