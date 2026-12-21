package org.jestron.roseac.listener;

import org.bukkit.block.Block;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.data.PlayerData;
import org.jestron.roseac.net.Pkt;

/** Blok olaylari. */
public final class WorldListener implements Listener {

    private final RoseAC plugin;

    public WorldListener(RoseAC plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        PlayerData d = plugin.data(e.getPlayer());
        if (d == null) {
            return;
        }
        Block a = e.getBlockAgainst(), b = e.getBlockPlaced();
        d.building.placing(b, e.getBlockReplacedState().getType());
        if (!d.drainUntil(Pkt.Type.PLACE, a.getX(), a.getY(), a.getZ())) {
            d.drainUntil(Pkt.Type.PLACE, b.getX(), b.getY(), b.getZ());
        }
        d.building.placing(null, null);
        if (d.frozen || d.building.placeDenied(b.getX(), b.getY(), b.getZ())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        PlayerData d = plugin.data(e.getPlayer());
        if (d == null) {
            return;
        }
        Block b = e.getBlock();
        for (int i = 0; i < 4 && d.drainUntil(Pkt.Type.DIG, b.getX(), b.getY(), b.getZ()); i++) {
            continue;
        }
        if (d.frozen || d.building.breakDenied(b)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMined(BlockBreakEvent e) {
        PlayerData d = plugin.data(e.getPlayer());
        if (d != null) {
            d.misc.blockMined(e.getBlock());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onExtend(BlockPistonExtendEvent e) {
        plugin.world().piston(e.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onRetract(BlockPistonRetractEvent e) {
        plugin.world().piston(e.getBlock());
    }
}
