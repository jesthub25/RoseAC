package org.jestron.roseac.gui;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.InventoryHolder;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.compat.Sched;

/** Menulerden esya alinmasini engeller ve tiklamalari dagitir. */
public final class MenuListener implements Listener {

    private final RoseAC plugin;

    public MenuListener(RoseAC plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onClick(InventoryClickEvent e) {
        InventoryHolder h = e.getInventory().getHolder();
        if (!(h instanceof Menu)) {
            return;
        }
        e.setCancelled(true);
        if (e.getClickedInventory() != e.getInventory() || !(e.getWhoClicked() instanceof Player)) {
            return;
        }
        Player p = (Player) e.getWhoClicked();
        int slot = e.getSlot();
        if (p.hasPermission("roseac.izle")) {
            // Tiklama olayi bitmeden menu degistirmek esyalari bozabilir.
            ClickType type = e.getClick();
            Sched.later(plugin, () -> Sched.player(plugin, p, () -> ((Menu) h).click(slot, type)), 1);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Menu) {
            e.setCancelled(true);
        }
    }
}
