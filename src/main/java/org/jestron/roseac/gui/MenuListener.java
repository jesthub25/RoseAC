package org.jestron.roseac.gui;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.InventoryHolder;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.compat.Sched;

import java.util.ArrayList;
import java.util.UUID;

/** Menulerden esya alinmasini engeller ve tiklamalari dagitir. */
public final class MenuListener implements Listener {

    private final RoseAC plugin;

    public MenuListener(RoseAC plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onClick(InventoryClickEvent e) {
        if (!Menu.viewers().contains(e.getWhoClicked().getUniqueId())) {
            // Sandiklarda getHolder() blogun kopyasini cikarir; bosuna yapilmaz
            return;
        }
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
        if (((Menu) h).allowed(p)) {
            // Tiklama olayi bitmeden menu degistirmek esyalari bozabilir.
            ClickType type = e.getClick();
            Sched.later(plugin, () -> Sched.player(plugin, p, () -> {
                // Arada menu kapandiysa ya da degistiyse tiklama gecersizdir
                if (p.isOnline() && e.getInventory().getViewers().contains(p)) {
                    ((Menu) h).click(slot, type);
                }
            }), 1);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onClose(InventoryCloseEvent e) {
        if (!Menu.viewers().contains(e.getPlayer().getUniqueId())) {
            return;
        }
        InventoryHolder h = e.getInventory().getHolder();
        if (h instanceof Menu && e.getPlayer() instanceof Player) {
            ((Menu) h).closed((Player) e.getPlayer());
        }
    }

    /** Eklenti kapanirken acik menuler kapanir; dinleyici olmadan simgeler alinabilirdi. */
    public static void closeAll() {
        for (UUID id : new ArrayList<>(Menu.viewers())) {
            Player p = Bukkit.getPlayer(id);
            try {
                if (p != null) {
                    p.closeInventory();
                }
            } catch (RuntimeException ignored) {
                // Folia kapanisinda baska bolgenin oyuncusu: baglanti zaten kesiliyor
            }
        }
        Menu.viewers().clear();
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDrag(InventoryDragEvent e) {
        if (Menu.viewers().contains(e.getWhoClicked().getUniqueId()) && e.getInventory().getHolder() instanceof Menu) {
            e.setCancelled(true);
        }
    }
}
