package org.jestron.roseac.fight;

import org.bukkit.Location;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;

/** Savastaki oyuncu pvp'ye kapali bolgeye yuruyemez. */
final class BorderListener implements Listener {

    private final Fights fights;

    BorderListener(Fights fights) {
        this.fights = fights;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        if (fights.idle()) {
            return;
        }
        Location a = e.getFrom(), b = e.getTo();
        if (b == null || a.getBlockX() == b.getBlockX() && a.getBlockY() == b.getBlockY() && a.getBlockZ() == b.getBlockZ()) {
            return;
        }
        if (Boolean.getBoolean("roseac.savas.iz")) System.out.println("SINIR " + b.getX() + " savasta=" + fights.in(e.getPlayer().getUniqueId()) + " girer=" + fights.enters(a, b) + " iptal=" + e.isCancelled() + (b.getX() > 49 && b.getX() < 52 ? fights.trace(b).replace("\n", " SINIR ") : ""));
        if (fights.in(e.getPlayer().getUniqueId()) && fights.enters(a, b)) {
            e.setCancelled(true);
            fights.refuse(e.getPlayer(), "bolge-yok");
        }
    }
}
