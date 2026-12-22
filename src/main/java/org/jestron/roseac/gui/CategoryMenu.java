package org.jestron.roseac.gui;

import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.check.Category;
import org.jestron.roseac.check.CheckConfig;
import org.jestron.roseac.check.CheckType;
import org.jestron.roseac.config.Checks;

import java.io.IOException;
import java.util.List;

/** Bir kategorideki kontroller; tiklayarak ayarlanir ve dosyaya yazilir. */
final class CategoryMenu extends Menu {

    private final Category category;

    CategoryMenu(RoseAC plugin, Category category) {
        super(plugin, 54, plugin.messages().text("menu.kategori", "kategori", category.title, "duzey", plugin.checks().level));
        this.category = category;
    }

    @Override
    void draw(Player viewer) {
        int slot = 0;
        for (CheckType t : CheckType.ALL) {
            if (t.category != category || slot >= 45) {
                continue;
            }
            CheckConfig c = plugin.checks().get(t);
            List<String> lore = lines("menu.kontrol", "aciklama", t.description,
                    "durum", text(c.enabled ? "menu.acik" : "menu.kapali"), "engelle", text(c.block ? "menu.acik" : "menu.kapali"),
                    "seviye", CheckConfig.levelName(c.level), "ceza", c.punishment, "ceza-vl", Checks.number(c.punishAt));
            set(slot++, item(c.enabled ? Material.LIME_DYE : Material.GRAY_DYE, (c.enabled ? ChatColor.GREEN : ChatColor.RED) + t.display(), lore),
                    k -> change(viewer, t, c, k));
        }
        bottom();
        set(49, item(Material.ARROW, text("menu.geri"), null), k -> new MainMenu(plugin).open(viewer));
    }

    private void change(Player viewer, CheckType t, CheckConfig c, ClickType k) {
        if (!viewer.hasPermission("roseac.admin")) {
            return;
        }
        try {
            switch (k) {
                case LEFT:
                    c.enabled = !c.enabled;
                    plugin.checks().save(t, "aktif", String.valueOf(c.enabled));
                    break;
                case RIGHT:
                    c.level = (c.level + 1) % 3;
                    plugin.checks().save(t, "seviye", CheckConfig.levelName(c.level));
                    break;
                case SHIFT_LEFT:
                    List<String> names = plugin.punishments().names();
                    c.punishment = names.get((names.indexOf(c.punishment) + 1) % names.size());
                    plugin.checks().save(t, "ceza", c.punishment);
                    break;
                case SHIFT_RIGHT:
                    c.block = !c.block;
                    plugin.checks().save(t, "engelle", String.valueOf(c.block));
                    break;
                case DROP:
                case CONTROL_DROP:
                    c.punishAt = Math.max(1, Math.min(500, c.punishAt + (k == ClickType.DROP ? 5 : -5)));
                    plugin.checks().save(t, "ceza-vl", Checks.number(c.punishAt));
                    break;
                default:
                    return;
            }
        } catch (IOException e) {
            plugin.getLogger().warning("Düzey dosyası yazılamadı: " + e.getMessage());
        }
        redraw(viewer);
    }
}
