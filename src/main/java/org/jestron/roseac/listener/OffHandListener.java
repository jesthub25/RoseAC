package org.jestron.roseac.listener;

import org.bukkit.Material;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.compat.Sched;
import org.jestron.roseac.data.PlayerData;

/** Sol ele havai fisek alinamaz (config.yml > sol-el > fisek-yasak). */
public final class OffHandListener implements Listener {

    /** Oyuncu envanterindeki sol el yuvasi; kendi envanteri acikken pencere numarasi 45'tir. */
    private static final int SLOT = 40;
    private static final int RAW_SLOT = 45;

    private final RoseAC plugin;

    public OffHandListener(RoseAC plugin) {
        this.plugin = plugin;
    }

    private static boolean rocket(ItemStack i) {
        return i != null && i.getType() == Material.FIREWORK_ROCKET;
    }

    private static boolean applies(RoseAC plugin, Player p) {
        return plugin.settings().offHandRocketBanned && !plugin.settings().onlyAlert && !p.hasPermission("roseac.muaf")
                && !plugin.settings().disabledWorlds.contains(p.getWorld().getName());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSwap(PlayerSwapHandItemsEvent e) {
        if (rocket(e.getOffHandItem()) && applies(plugin, e.getPlayer())) {
            e.setCancelled(true);
            refused(e.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onClick(InventoryClickEvent e) {
        HumanEntity h = e.getWhoClicked();
        if (!(h instanceof Player)) {
            return;
        }
        String click = e.getClick().name();
        ItemStack going = null;
        if (click.equals("SWAP_OFFHAND")) {
            // Fare bir yuvanin ustundeyken F
            going = e.getCurrentItem();
        } else if (e.getSlot() == SLOT && e.getClickedInventory() instanceof PlayerInventory) {
            going = click.equals("NUMBER_KEY") ? h.getInventory().getItem(e.getHotbarButton()) : e.getCursor();
        }
        if (rocket(going) && applies(plugin, (Player) h)) {
            e.setCancelled(true);
            refused((Player) h);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDrag(InventoryDragEvent e) {
        if (e.getWhoClicked() instanceof Player && e.getInventory().getType() == InventoryType.CRAFTING && e.getRawSlots().contains(RAW_SLOT)
                && rocket(e.getOldCursor()) && applies(plugin, (Player) e.getWhoClicked())) {
            e.setCancelled(true);
            refused((Player) e.getWhoClicked());
        }
    }

    private void refused(Player p) {
        PlayerData d = plugin.data(p);
        if (d != null) {
            if (p.isGliding()) {
                // Gizli fisek hilesi fisegi alamasa da denemesi kayda gecer
                d.misc.rocketUsed(true);
            }
            tell(plugin, d);
        }
        // Istemci tiklamayi kendi ekraninda yapmis olabilir; olay bitmeden yenilenmez
        Sched.later(plugin, () -> Sched.player(plugin, p, () -> {
            if (p.isOnline()) {
                p.updateInventory();
            }
        }), 1);
    }

    private static void tell(RoseAC plugin, PlayerData d) {
        long now = System.currentTimeMillis();
        if (now - d.offHandTold > 2000) {
            d.offHandTold = now;
            plugin.messages().send(d.player, "sol-el.fisek-yasak");
        }
    }

    /** Saniyede bir: girerken elinde olan ya da baska bir eklentinin sol ele koydugu fisek cantaya, yer yoksa yere. */
    public static void sweep(RoseAC plugin, PlayerData d) {
        Player p = d.player;
        PlayerInventory inv = p.getInventory();
        if (!rocket(inv.getItemInOffHand()) || p.isDead() || !applies(plugin, p)) {
            return;
        }
        ItemStack item = inv.getItemInOffHand().clone();
        inv.setItemInOffHand(null);
        for (ItemStack left : inv.addItem(item).values()) {
            p.getWorld().dropItem(p.getLocation(), left);
        }
        tell(plugin, d);
    }
}
