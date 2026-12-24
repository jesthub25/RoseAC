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
import org.bukkit.event.player.PlayerKickEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.vehicle.VehicleEnterEvent;
import org.jestron.roseac.RoseAC;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Kontroldeki oyuncunun sohbeti, komutlari ve alandan cikamamasi. Yalnizca suren bir kontrol varken kayitlidir. */
final class ControlListener implements Listener {

    private static final Set<String> WHISPERS = new HashSet<>(Arrays.asList("msg", "tell", "w", "m", "t", "whisper", "pm", "dm", "mesaj", "ozelmesaj", "fisilda", "fısılda", "emsg", "etell"));

    private final RoseAC plugin;
    private final Controls controls;

    ControlListener(RoseAC plugin, Controls controls) {
        this.plugin = plugin;
        this.controls = controls;
    }

    // ------------------------------------------------------------------ sohbet ve komut

    /** Iptal edilmis iletiye de bakilir: susturulmus oyuncu kodunu gonderemedigi icin yasaklanmasin. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(AsyncPlayerChatEvent e) {
        Player p = e.getPlayer();
        Session s = controls.of(p.getUniqueId());
        if (s != null) {
            e.setCancelled(true);
            controls.fromPlayer(s, p, e.getMessage());
            return;
        }
        s = controls.by(p);
        if (s == null || e.isCancelled() || plugin.staffChat().claims(p, e.getMessage())) {
            return;
        }
        String mark = plugin.rules().publicMark, text = e.getMessage();
        if (!mark.isEmpty() && text.startsWith(mark) && text.length() > mark.length()) {
            e.setMessage(text.substring(mark.length()).trim());
        } else {
            e.setCancelled(true);
            controls.fromStaff(s, text);
        }
    }

    /** Genel sohbet kontroldeki oyuncuya gitmez. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPublicChat(AsyncPlayerChatEvent e) {
        try {
            e.getRecipients().removeIf(p -> controls.of(p.getUniqueId()) != null);
        } catch (UnsupportedOperationException ignored) {
            // Sohbet eklentisi listeyi kilitlemis
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        Player p = e.getPlayer();
        String line = e.getMessage().trim();
        int space = line.indexOf(' ');
        String name = (space < 0 ? line : line.substring(0, space)).toLowerCase(Locale.ROOT).replaceFirst("^/", "");
        name = name.substring(name.indexOf(':') + 1);
        if (controls.of(p.getUniqueId()) == null) {
            if (space > 0 && WHISPERS.contains(name) && !p.hasPermission("roseac.kontrol")) {
                // Disaridan "hileni sil" diye haber verilmesin
                Session s = controls.find(line.substring(space + 1).trim().split(" ")[0]);
                if (s != null) {
                    e.setCancelled(true);
                    plugin.messages().send(p, "kontrol.fisilti-yok", "oyuncu", s.name);
                }
            }
            return;
        }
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

    // ------------------------------------------------------------------ cikis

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
        if (who instanceof Player && controls.of(who.getUniqueId()) != null) {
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
