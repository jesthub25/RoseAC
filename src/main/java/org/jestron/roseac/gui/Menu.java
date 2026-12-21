package org.jestron.roseac.gui;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.jestron.roseac.RoseAC;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** Menulerin ortak tabani. Her yuva kendi tiklama isini tasir. */
abstract class Menu implements InventoryHolder {

    final RoseAC plugin;
    private final Inventory inventory;
    private final Map<Integer, Consumer<ClickType>> actions = new HashMap<>();

    Menu(RoseAC plugin, int size, String title) {
        this.plugin = plugin;
        this.inventory = Bukkit.createInventory(this, size, title.length() > 32 ? title.substring(0, 32) : title);
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    abstract void draw(Player viewer);

    void open(Player p) {
        redraw(p);
        p.openInventory(inventory);
    }

    void redraw(Player p) {
        actions.clear();
        inventory.clear();
        draw(p);
    }

    void set(int slot, ItemStack item, Consumer<ClickType> action) {
        inventory.setItem(slot, item);
        if (action != null) {
            actions.put(slot, action);
        }
    }

    void click(int slot, ClickType type) {
        Consumer<ClickType> a = actions.get(slot);
        if (a != null) {
            a.accept(type);
        }
    }

    String text(String key, Object... args) {
        return plugin.messages().text(key, args);
    }

    List<String> lines(String key, Object... args) {
        return plugin.messages().lines(key, args);
    }

    static ItemStack item(Material m, String name, List<String> lore) {
        ItemStack i = new ItemStack(m);
        ItemMeta meta = i.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(name);
            meta.setLore(lore);
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
            i.setItemMeta(meta);
        }
        return i;
    }

    static ItemStack head(OfflinePlayer p, String name, List<String> lore) {
        ItemStack i = item(Material.PLAYER_HEAD, name, lore);
        if (i.getItemMeta() instanceof SkullMeta) {
            SkullMeta s = (SkullMeta) i.getItemMeta();
            s.setOwningPlayer(p);
            i.setItemMeta(s);
        }
        return i;
    }

    static Material material(String name, Material fallback) {
        Material m = Material.getMaterial(name);
        return m == null ? fallback : m;
    }
}
