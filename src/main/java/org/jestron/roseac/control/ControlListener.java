package org.jestron.roseac.control;

import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerKickEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.vehicle.VehicleEnterEvent;
import org.jestron.roseac.RoseAC;

import java.util.Locale;

/** Kontroldeki oyuncunun sohbeti, komutlari ve alandan cikamamasi. Kontrol yokken hicbir olaya dokunmaz. */
public final class ControlListener implements Listener {

    private final RoseAC plugin;
    private final Controls controls;

    public ControlListener(RoseAC plugin) {
        this.plugin = plugin;
        this.controls = plugin.controls();
    }

    // ------------------------------------------------------------------ sohbet ve komut

    /** Iptal edilmis iletiye de bakilir: susturulmus oyuncu kodunu gonderemedigi icin yasaklanmasin. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(AsyncPlayerChatEvent e) {
        if (controls.idle()) {
            return;
        }
        Player p = e.getPlayer();
        Session s = controls.of(p.getUniqueId());
        if (s != null) {
            e.setCancelled(true);
            controls.fromPlayer(s, p, e.getMessage());
            return;
        }
        s = controls.by(p);
        if (s == null || e.isCancelled()) {
            return;
        }
        String mark = plugin.rules().publicMark, text = e.getMessage();
        if (!mark.isEmpty() && text.startsWith(mark) && text.length() > mark.length()) {
            e.setMessage(text.substring(mark.length()).trim());
        } else {
            e.setCancelled(true);
            controls.fromStaff(s, p, text);
        }
    }

    /** Genel sohbet kontroldeki oyuncuya gitmez. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPublicChat(AsyncPlayerChatEvent e) {
        if (controls.idle()) {
            return;
        }
        try {
            e.getRecipients().removeIf(p -> controls.of(p.getUniqueId()) != null);
        } catch (UnsupportedOperationException ignored) {
            // Sohbet eklentisi listeyi kilitlemis
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        Player p = e.getPlayer();
        if (controls.of(p.getUniqueId()) == null) {
            return;
        }
        String line = e.getMessage().trim();
        int space = line.indexOf(' ');
        String name = (space < 0 ? line : line.substring(0, space)).toLowerCase(Locale.ROOT).replaceFirst("^/(roseac:)?", "");
        if (name.equals("kontrol")) {
            // Ayni adli komutu olan baska eklenti varsa da bize gelsin
            e.setCancelled(true);
            controls.answer(p, space < 0 ? "" : line.substring(space + 1).trim());
        } else if (name.equals("itiraf")) {
            e.setCancelled(true);
            controls.confess(p);
        } else if (!plugin.rules().commands.contains(name)) {
            e.setCancelled(true);
            plugin.messages().send(p, "kontrol.komut-yok");
        }
    }

    // ------------------------------------------------------------------ giris ve cikis

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        controls.join(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent e) {
        controls.quit(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onKick(PlayerKickEvent e) {
        controls.kicked(e.getPlayer());
    }

    // ------------------------------------------------------------------ alan

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        Session s = controls.of(e.getPlayer().getUniqueId());
        Location to = e.getTo();
        if (s != null && to != null && !controls.allows(s, to)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onRespawn(PlayerRespawnEvent e) {
        Session s = controls.of(e.getPlayer().getUniqueId());
        Location to = s == null ? null : s.area.player.location();
        if (to != null) {
            e.setRespawnLocation(to);
        }
    }

    private void stop(Entity who, Cancellable e) {
        if (!controls.idle() && who instanceof Player && controls.of(who.getUniqueId()) != null) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        stop(e.getEntity(), e);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent e) {
        Entity by = e.getDamager();
        if (by instanceof Projectile && ((Projectile) by).getShooter() instanceof Entity) {
            by = (Entity) ((Projectile) by).getShooter();
        }
        stop(by, e);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onHunger(FoodLevelChangeEvent e) {
        stop(e.getEntity(), e);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) {
        stop(e.getPlayer(), e);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent e) {
        stop(e.getEntity(), e);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        stop(e.getPlayer(), e);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        stop(e.getPlayer(), e);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onInteract(PlayerInteractEvent e) {
        stop(e.getPlayer(), e);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent e) {
        stop(e.getPlayer(), e);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onInteractAt(PlayerInteractAtEntityEvent e) {
        stop(e.getPlayer(), e);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onInventory(InventoryClickEvent e) {
        stop(e.getWhoClicked(), e);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onSwap(PlayerSwapHandItemsEvent e) {
        stop(e.getPlayer(), e);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onVehicle(VehicleEnterEvent e) {
        stop(e.getEntered(), e);
    }
}
