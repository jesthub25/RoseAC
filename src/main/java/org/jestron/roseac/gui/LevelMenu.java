package org.jestron.roseac.gui;

import org.bukkit.Material;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.check.CheckType;
import org.jestron.roseac.compat.Compat;
import org.jestron.roseac.config.Checks;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** /roseac duzey: basit, orta, zor ve sunucu sahibinin kendi duzeyleri. */
public final class LevelMenu extends Menu {

    private LevelMenu(RoseAC plugin) {
        super(plugin, 45, plugin.messages().text("duzey.baslik"));
    }

    public static void show(RoseAC plugin, Player p) {
        new LevelMenu(plugin).open(p);
    }

    /** Duzeyin renkli adi; kendi eklenenlerde dosya adi. */
    public static String title(RoseAC plugin, String level) {
        return Checks.BUILTIN.contains(level) ? plugin.messages().text("duzey.ad-" + level) : plugin.messages().text("duzey.ad-ozel", "ad", level);
    }

    private static String color(String level) {
        switch (level) {
            case "basit":
                return "LIME";
            case "orta":
                return "YELLOW";
            case "zor":
                return "RED";
            default:
                return "PURPLE";
        }
    }

    private static Material icon(String level) {
        switch (level) {
            case "basit":
                return material("LIME_CONCRETE", Material.PAPER);
            case "orta":
                return material("YELLOW_CONCRETE", Material.PAPER);
            case "zor":
                return material("RED_CONCRETE", Material.PAPER);
            default:
                return material("PURPLE_CONCRETE", Material.PAPER);
        }
    }

    @Override
    void draw(Player viewer) {
        Checks active = plugin.checks();
        fill(pane("BLACK"), 0, 9);
        fill(pane("BLACK"), 36, 45);
        fill(pane(color(active.level)), 9, 18);
        set(4, item(Material.SHIELD, text("duzey.simge-ad"), lines("duzey.aciklama")), null);
        int[] slots = centred(3, 2);
        for (int i = 0; i < slots.length; i++) {
            place(viewer, slots[i], plugin.levels().get(Checks.BUILTIN.get(i)));
        }
        List<Checks> own = new ArrayList<>(plugin.levels().values());
        own.removeIf(c -> Checks.BUILTIN.contains(c.level));
        int[] rest = centred(Math.min(9, own.size()), 3);
        for (int i = 0; i < rest.length; i++) {
            place(viewer, rest[i], own.get(i));
        }
        set(36, item(Material.BARRIER, text("menu.geri"), null), k -> new MainMenu(plugin).open(viewer));
        set(44, item(Material.KNOWLEDGE_BOOK, text("menu.yardim-ad"), lines("menu.yardim")), k -> HelpMenu.show(plugin, viewer, "duzeyler"));
    }

    private void place(Player viewer, int slot, Checks c) {
        if (c == null) {
            return;
        }
        boolean active = c.level.equals(plugin.checks().level), admin = viewer.hasPermission("roseac.admin");
        List<String> lore = lines("duzey.bilgi", "aciklama", c.about, "aktif", c.active(), "cezali", c.punishing(), "cps", c.maxCps,
                "fly", vl(c, CheckType.FLY_A), "speed", vl(c, CheckType.SPEED_A), "reach", vl(c, CheckType.REACH_A), "killaura", vl(c, CheckType.KILLAURA_A),
                "scaffold", vl(c, CheckType.SCAFFOLD_A), "dosya", Checks.FOLDER + "/" + c.level + ".yml");
        lore.addAll(lines(active ? "duzey.secili" : admin ? "duzey.sec" : "duzey.yetkisiz"));
        if (admin && Checks.BUILTIN.contains(c.level)) {
            lore.addAll(lines("duzey.sifirla"));
        }
        ItemStack i = item(icon(c.level), title(plugin, c.level), lore);
        set(slot, active ? glow(i) : i, k -> click(viewer, c, k));
    }

    private static String vl(Checks c, CheckType t) {
        return Checks.number(c.get(t).punishAt);
    }

    private void click(Player viewer, Checks c, ClickType k) {
        if (!viewer.hasPermission("roseac.admin")) {
            return;
        }
        try {
            if (k == ClickType.SHIFT_RIGHT && Checks.BUILTIN.contains(c.level)) {
                plugin.resetLevel(c.level);
                plugin.messages().send(viewer, "duzey.sifirlandi", "duzey", title(plugin, c.level));
            } else if (!c.level.equals(plugin.checks().level)) {
                plugin.level(c.level);
                plugin.alerts().staff(plugin.messages().text("duzey.degisti", "duzey", title(plugin, c.level), "oyuncu", viewer.getName()));
                if (!plugin.alerts().enabled(viewer)) {
                    plugin.messages().send(viewer, "duzey.degisti", "duzey", title(plugin, c.level), "oyuncu", viewer.getName());
                }
            } else {
                Compat.sound(viewer, "block.note_block.hat", 0.7f, 1.2f);
                return;
            }
        } catch (IOException | InvalidConfigurationException e) {
            plugin.getLogger().warning("Düzey değiştirilemedi: " + e.getMessage());
            plugin.messages().send(viewer, "komut.hata");
            return;
        }
        sweep(viewer, pane(color(c.level)), true, () -> draw(viewer), () -> Compat.sound(viewer, "block.beacon.activate", 0.6f, 1.4f));
    }
}
