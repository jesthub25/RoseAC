package org.jestron.roseac.listener;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntitySpawnEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRegisterChannelEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerRiptideEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.vehicle.VehicleExitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.FireworkMeta;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.check.CheckType;
import org.jestron.roseac.compat.Compat;
import org.jestron.roseac.compat.Sched;
import org.jestron.roseac.data.PlayerData;
import org.jestron.roseac.net.Pkt;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** Oyuncu olaylari: baglanma, vurus, envanter, olta ve dondurma. */
public final class PlayerListener implements Listener {

    private static final String BRAND = "minecraft:brand";

    private final RoseAC plugin;

    public PlayerListener(RoseAC plugin) {
        this.plugin = plugin;
        try {
            Bukkit.getMessenger().registerIncomingPluginChannel(plugin, BRAND, (channel, p, data) -> {
                PlayerData d = plugin.data(p);
                if (d != null && data.length > 1 && data.length < 200) {
                    d.brand = new String(data, 1, data.length - 1, StandardCharsets.UTF_8);
                }
            });
        } catch (RuntimeException e) {
            plugin.getLogger().fine("Marka kanalı dinlenemedi: " + e.getMessage());
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        plugin.add(p);
        plugin.alerts().join(p);
        plugin.watch().join(p);
        PlayerData joined = plugin.data(p);
        if (joined != null && joined.frozen) {
            plugin.messages().send(p, "dondurma.mesaj");
            plugin.alerts().staff(plugin.messages().text("dondurma.girdi", "oyuncu", p.getName()));
            plugin.discord().note(p.getName(), plugin.messages().plain("dondurma.girdi", "oyuncu", p.getName()));
        }
        Sched.later(plugin, () -> {
            if (p.isOnline()) {
                Sched.player(plugin, p, () -> brand(p));
            }
        }, 60);
    }

    private void brand(Player p) {
        PlayerData d = plugin.data(p);
        if (d == null) {
            return;
        }
        String b = Compat.brand(p);
        if (b != null) {
            d.brand = b;
        }
        for (String c : p.getListeningPluginChannels()) {
            // 1.20.2+ istemci kanallarini oyuncu olusmadan once bildirir; olay kacmis olabilir.
            if (channel(d, c)) {
                break;
            }
        }
        if (d.brand != null) {
            for (String s : plugin.settings().bannedBrands) {
                if (d.brand.toLowerCase(Locale.ROOT).contains(s)) {
                    d.flag(CheckType.CLIENT_A, 1, "marka=" + d.brand);
                    return;
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChannel(PlayerRegisterChannelEvent e) {
        PlayerData d = plugin.data(e.getPlayer());
        if (d == null) {
            return;
        }
        channel(d, e.getChannel());
    }

    private boolean channel(PlayerData d, String name) {
        String c = name.toLowerCase(Locale.ROOT);
        for (String s : plugin.settings().bannedChannels) {
            if (c.contains(s)) {
                if (!d.channelSeen) {
                    d.channelSeen = true;
                    Sched.player(plugin, d.player, () -> d.flag(CheckType.CLIENT_A, 1, "kanal=" + c));
                }
                return true;
            }
        }
        return false;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        PlayerData d = plugin.data(e.getPlayer());
        if (d != null && d.frozen) {
            plugin.alerts().staff(plugin.messages().text("dondurma.cikti", "oyuncu", d.name));
            plugin.discord().note(d.name, plugin.messages().plain("dondurma.cikti", "oyuncu", d.name));
        }
        plugin.reports().left(e.getPlayer(), d);
        plugin.remove(e.getPlayer());
        plugin.alerts().quit(e.getPlayer());
        plugin.watch().quit(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent e) {
        exempt(e.getPlayer(), 20);
        PlayerData d = plugin.data(e.getPlayer());
        if (d != null) {
            d.respawned();
            d.moved(e.getRespawnLocation());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorld(PlayerChangedWorldEvent e) {
        exempt(e.getPlayer(), 20);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        PlayerData d = plugin.data(e.getPlayer());
        if (d != null) {
            d.moved(e.getCause() == PlayerTeleportEvent.TeleportCause.UNKNOWN ? null : e.getTo());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onVehicleExit(VehicleExitEvent e) {
        if (e.getExited() instanceof Player) {
            exempt((Player) e.getExited(), 10);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRiptide(PlayerRiptideEvent e) {
        exempt(e.getPlayer(), 30);
    }

    private void exempt(Player p, int ticks) {
        PlayerData d = plugin.data(p);
        if (d != null) {
            d.exempt(ticks);
        }
    }

    // ------------------------------------------------------------------ vurus

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof Player) || e.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK) {
            return;
        }
        PlayerData d = plugin.data((Player) e.getDamager());
        if (d == null) {
            return;
        }
        if (d.frozen) {
            e.setCancelled(true);
            return;
        }
        int id = e.getEntity().getEntityId();
        d.drainUntil(Pkt.Type.ATTACK, id, 0, 0);
        if (d.combat.reaches(e.getEntity()) || d.combat.denies(id) && !d.bypassed()) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player) {
            PlayerData d = plugin.data((Player) e.getEntity());
            if (d != null && d.frozen) {
                e.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTotem(EntityResurrectEvent e) {
        if (e.getEntity() instanceof Player) {
            PlayerData d = plugin.data((Player) e.getEntity());
            if (d != null) {
                d.misc.totemPopped();
            }
        }
    }

    // ------------------------------------------------------------------ envanter ve esya

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onOpen(InventoryOpenEvent e) {
        if (e.getPlayer() instanceof Player) {
            PlayerData d = plugin.data((Player) e.getPlayer());
            if (d != null) {
                d.misc.containerOpened();
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onClose(InventoryCloseEvent e) {
        if (e.getPlayer() instanceof Player) {
            PlayerData d = plugin.data((Player) e.getPlayer());
            if (d != null) {
                d.misc.containerClosed();
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent e) {
        PlayerData d = plugin.data(e.getPlayer());
        if (d == null) {
            return;
        }
        if (d.frozen) {
            e.setCancelled(true);
            return;
        }
        ItemStack item = e.getItem();
        if (item != null && item.getType() == Material.FIREWORK_ROCKET && (e.getPlayer().isGliding() || d.gliding.max() > 0)) {
            if (e.getPlayer().isGliding() && d.misc.rocketUsed(e.getHand() == EquipmentSlot.OFF_HAND)) {
                e.setCancelled(true);
                return;
            }
            int power = item.getItemMeta() instanceof FireworkMeta ? ((FireworkMeta) item.getItemMeta()).getPower() : 1;
            d.rocket(power);
        }
    }

    /** Eklentinin verdigi itme (sonsuz fisek, /boost): oyuncu esyayi kullanmadan da fisek dogar. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onRocket(EntitySpawnEvent e) {
        if (!(e.getEntity() instanceof Firework)) {
            return;
        }
        Firework f = (Firework) e.getEntity();
        Location at = e.getLocation();
        for (Player p : at.getWorld().getPlayers()) {
            if (p.isGliding() && p.getLocation().distanceSquared(at) < 16) {
                PlayerData d = plugin.data(p);
                if (d != null) {
                    d.rocket(f.getFireworkMeta().getPower());
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onFish(PlayerFishEvent e) {
        PlayerData d = plugin.data(e.getPlayer());
        if (e.getState() == PlayerFishEvent.State.CAUGHT_ENTITY && !e.isCancelled()) {
            Entity c = e.getCaught();
            if (c instanceof Player) {
                PlayerData v = plugin.data((Player) c);
                if (v != null) {
                    // Cekilme istemcide hesaplanir, hiz paketi gelmez.
                    Location a = e.getPlayer().getLocation(), b = c.getLocation();
                    v.movement.addOptional((a.getX() - b.getX()) * 0.1, (a.getY() - b.getY()) * 0.1, (a.getZ() - b.getZ()) * 0.1);
                }
            }
        }
        if (d == null) {
            return;
        }
        if (e.getState() == PlayerFishEvent.State.BITE) {
            d.misc.bite();
        } else if (e.getState() == PlayerFishEvent.State.CAUGHT_FISH) {
            d.misc.reeled();
        }
    }

    // ------------------------------------------------------------------ dondurma

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) {
        PlayerData d = plugin.data(e.getPlayer());
        if (d != null && d.frozen) {
            e.setCancelled(true);
        }
    }

    private boolean frozen(Entity p) {
        PlayerData d = p instanceof Player ? plugin.data((Player) p) : null;
        return d != null && d.frozen;
    }

    /** Ata, tekneye binme, koylu ve esya cercevesi. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent e) {
        if (frozen(e.getPlayer())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onInteractAt(PlayerInteractAtEntityEvent e) {
        if (frozen(e.getPlayer())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onInventory(InventoryClickEvent e) {
        if (frozen(e.getWhoClicked())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onEat(PlayerItemConsumeEvent e) {
        if (frozen(e.getPlayer())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onSwap(PlayerSwapHandItemsEvent e) {
        if (frozen(e.getPlayer())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        PlayerData d = plugin.data(e.getPlayer());
        if (d == null || !d.frozen) {
            return;
        }
        String c = e.getMessage().toLowerCase(Locale.ROOT).split(" ")[0];
        if (!c.equals("/msg") && !c.equals("/r") && !c.equals("/tell") && !c.equals("/w") && !c.equals("/m") && !c.equals("/reply")) {
            e.setCancelled(true);
            plugin.messages().send(e.getPlayer(), "dondurma.mesaj");
        }
    }
}
