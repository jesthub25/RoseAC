package org.jestron.roseac.fight;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.PluginIdentifiableCommand;
import org.bukkit.entity.AnimalTamer;
import org.bukkit.entity.AreaEffectCloud;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.entity.Tameable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByBlockEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityToggleGlideEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.PotionSplashEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerKickEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.metadata.MetadataValue;
import org.bukkit.potion.PotionEffect;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.config.FightRules;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Vuruslari savasa cevirir; savastakinin kacmasini engeller. */
final class FightListener implements Listener {

    private static final Set<String> HARMFUL = new HashSet<>(Arrays.asList("POISON", "SLOW", "SLOWNESS", "WEAKNESS", "HARM", "INSTANT_DAMAGE", "WITHER", "BLINDNESS", "CONFUSION", "NAUSEA",
            "HUNGER", "SLOW_DIGGING", "MINING_FATIGUE", "DARKNESS", "INFESTED", "OOZING", "WEAVING", "WIND_CHARGED"));
    /** Oyuncunun kendi basina getirebildigi atilmalar: bunlarla savastan kacilamaz. */
    private static final Set<String> OWN = new HashSet<>(Arrays.asList("TIMEOUT", "SPAM", "INVALID_VEHICLE_MOVEMENT", "INVALID_PLAYER_MOVEMENT", "INVALID_ENTITY_ATTACKED", "INVALID_PAYLOAD", "INVALID_COOKIE",
            "ILLEGAL_ACTION", "ILLEGAL_CHARACTERS", "OUT_OF_ORDER_CHAT", "UNSIGNED_CHAT", "CHAT_VALIDATION_FAILED", "EXPIRED_PROFILE_PUBLIC_KEY", "INVALID_PUBLIC_KEY_SIGNATURE", "TOO_MANY_PENDING_CHATS",
            "SELF_INTERACTION", "DUPLICATE_LOGIN", "RESOURCE_PACK_REJECTION"));
    private static final String[] OWN_TEXTS = {"timed out", "disconnect.timeout", "disconnect.spam", "kicked for spamming", "another location", "duplicate_login", "illegal", "invalid", "internal exception"};
    /** ClanSwordPlugin'in kilic efektiyle cikan mob, mermi ve patlamalara koydugu sahip bilgisi. */
    private static final String OWNER = "csp_owner";

    private static final class Strike {
        final UUID by;
        final long time = System.nanoTime();
        final Location at;

        Strike(UUID by, Location at) {
            this.by = by;
            this.at = at;
        }

        boolean within(long ms) {
            return System.nanoTime() - time < ms * 1_000_000L;
        }
    }

    private final RoseAC plugin;
    private final Fights fights;
    /** Kristale son vuran: patlama ayni anda ya da zincirleme olur. */
    private final Map<UUID, Strike> crystals = new ConcurrentHashMap<>();
    /** Canlanma capasi ya da baska boyutta yatak patlatan. */
    private volatile Strike blast;

    FightListener(RoseAC plugin, Fights fights) {
        this.plugin = plugin;
        this.fights = fights;
    }

    // ------------------------------------------------------------------ vurus

    private static Player player(Object o) {
        return o instanceof Player ? (Player) o : null;
    }

    /** Zararin arkasindaki oyuncu; yoksa null. */
    private Player source(Entity d, int depth) {
        if (d == null || depth > 3) {
            return null;
        }
        if (d instanceof Player) {
            return (Player) d;
        }
        if (d.hasMetadata(OWNER)) {
            for (MetadataValue v : d.getMetadata(OWNER)) {
                try {
                    return Bukkit.getPlayer(UUID.fromString(v.asString()));
                } catch (IllegalArgumentException ignored) {
                    // Baska bir eklentinin degeri
                }
            }
        }
        if (d instanceof Projectile) {
            Object s = ((Projectile) d).getShooter();
            return s instanceof Entity ? source((Entity) s, depth + 1) : null;
        }
        if (d instanceof TNTPrimed) {
            return source(((TNTPrimed) d).getSource(), depth + 1);
        }
        if (d instanceof AreaEffectCloud) {
            return player(((AreaEffectCloud) d).getSource());
        }
        if (d instanceof EnderCrystal) {
            Strike s = crystals.get(d.getUniqueId());
            return s == null || !s.within(5000) ? null : Bukkit.getPlayer(s.by);
        }
        if (d instanceof Tameable) {
            AnimalTamer t = ((Tameable) d).getOwner();
            return t == null ? null : Bukkit.getPlayer(t.getUniqueId());
        }
        return null;
    }

    /** MONITOR: klan, bolge ve koruma eklentileri vurusu iptal ettiyse buraya gelmez. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent e) {
        Entity to = e.getEntity();
        boolean crystal = to instanceof EnderCrystal;
        if (!crystal && !(to instanceof Player) || !fights.rules().active) {
            return;
        }
        Player by = source(e.getDamager(), 0);
        if (by == null) {
            return;
        }
        if (crystal) {
            crystals.values().removeIf(s -> !s.within(5000));
            crystals.put(to.getUniqueId(), new Strike(by.getUniqueId(), null));
        } else if (e.getDamage() > 0 || fights.rules().harmless) {
            fights.hit(by, (Player) to);
        }
    }

    /** Capa ve yatak patlamasinin sahibi olayda yazmaz: ayni anda tiklayandan bulunur. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlast(EntityDamageByBlockEvent e) {
        Strike s = blast;
        if (s == null || !(e.getEntity() instanceof Player) || e.getCause() != EntityDamageEvent.DamageCause.BLOCK_EXPLOSION || !s.within(100)) {
            return;
        }
        Location at = e.getEntity().getLocation();
        Player by = at.getWorld() != null && at.getWorld().equals(s.at.getWorld()) && at.distanceSquared(s.at) < 256 ? Bukkit.getPlayer(s.by) : null;
        if (by != null) {
            fights.hit(by, (Player) e.getEntity());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSplash(PotionSplashEvent e) {
        Player by = fights.rules().active ? player(e.getPotion().getShooter()) : null;
        if (by == null || !harmful(e.getPotion().getEffects())) {
            return;
        }
        for (LivingEntity x : e.getAffectedEntities()) {
            if (x instanceof Player && e.getIntensity(x) > 0) {
                fights.hit(by, (Player) x);
            }
        }
    }

    private static boolean harmful(Iterable<PotionEffect> all) {
        for (PotionEffect p : all) {
            if (HARMFUL.contains(p.getType().getName().toUpperCase(Locale.ENGLISH))) {
                return true;
            }
        }
        return false;
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onFall(EntityDamageEvent e) {
        if (e.getCause() == EntityDamageEvent.DamageCause.FALL && e.getEntity() instanceof Player && fights.softens((Player) e.getEntity())) {
            e.setCancelled(true);
        }
    }

    // ------------------------------------------------------------------ bitis ve kacma

    /** Kacanin olumunu kendi iletimiz duyurur. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDeathMessage(PlayerDeathEvent e) {
        if (fights.executing(e.getEntity()) && fights.rules().announce) {
            e.setDeathMessage(null);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent e) {
        fights.died(e.getEntity());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onKick(PlayerKickEvent e) {
        if (!fights.idle()) {
            fights.kicked(e.getPlayer(), !own(cause(e), e.getReason()));
        }
    }

    /** Atilma nedeni (Paper); bilinmiyorsa bos. */
    private static String cause(PlayerKickEvent e) {
        try {
            return String.valueOf(PlayerKickEvent.class.getMethod("getCause").invoke(e));
        } catch (ReflectiveOperationException ignored) {
            return "";
        }
    }

    /** Oyuncu kendini mi attirdi: baglantiyi kopardi, spam yapti, bozuk paket gonderdi. */
    static boolean own(String cause, String reason) {
        if (!cause.isEmpty() && !cause.equals("UNKNOWN")) {
            return OWN.contains(cause);
        }
        String s = String.valueOf(reason).toLowerCase(Locale.ENGLISH);
        for (String x : OWN_TEXTS) {
            if (s.contains(x)) {
                return true;
            }
        }
        return false;
    }

    /** Esyalari kaydeden eklentilerden once: olen oyuncunun esyalari yere dusmus olsun. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent e) {
        fights.quit(e.getPlayer());
    }

    // ------------------------------------------------------------------ yasaklar

    private boolean in(Entity p) {
        return !fights.idle() && p instanceof Player && fights.in(p.getUniqueId());
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        Player p = e.getPlayer();
        if (!in(p)) {
            return;
        }
        FightRules r = fights.rules();
        String line = e.getMessage().trim().replaceFirst("^/", "").trim();
        int space = line.indexOf(' ');
        String label = (space < 0 ? line : line.substring(0, space)).toLowerCase(Locale.ROOT);
        List<String> names = new ArrayList<>();
        names.add(label.substring(label.indexOf(':') + 1));
        Command c = plugin.commands().find(label);
        if (c instanceof PluginIdentifiableCommand && ((PluginIdentifiableCommand) c).getPlugin() == plugin || !r.blacklist && p.hasPermission(Fights.PERMISSION)) {
            return;
        }
        if (c != null) {
            names.add(c.getName().substring(c.getName().indexOf(':') + 1));
            names.addAll(c.getAliases());
        }
        if (!r.allows(names, space < 0 ? "" : line.substring(space + 1))) {
            e.setCancelled(true);
            fights.refuse(p, "komut-yok");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onGlide(EntityToggleGlideEvent e) {
        if (e.isGliding() && in(e.getEntity()) && !fights.rules().elytra) {
            e.setCancelled(true);
            fights.refuse((Player) e.getEntity(), "elytra-yok");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        Player p = e.getPlayer();
        Location from = e.getFrom(), to = e.getTo();
        if (!in(p) || to == null) {
            return;
        }
        FightRules r = fights.rules();
        String key = null;
        switch (e.getCause().name()) {
            case "ENDER_PEARL":
                key = !r.pearl ? "inci-yok" : fights.enters(from, to) ? "bolge-yok" : null;
                break;
            case "CHORUS_FRUIT":
            case "CONSUMABLE_EFFECT":
                key = !r.chorus ? "nakarat-yok" : fights.enters(from, to) ? "bolge-yok" : null;
                break;
            case "NETHER_PORTAL":
            case "END_PORTAL":
            case "END_GATEWAY":
                key = r.portal ? null : "gecit-yok";
                break;
            case "PLUGIN":
                // Kisa isinlanmalar serbest: kilic efektleri ve hareket duzeltmeleri
                key = r.teleport || from.getWorld() != null && from.getWorld().equals(to.getWorld()) && from.distanceSquared(to) < 256 ? null : "isinlanma-yok";
                break;
            default:
        }
        if (key != null) {
            e.setCancelled(true);
            fights.refuse(p, key);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPortal(PlayerPortalEvent e) {
        if (in(e.getPlayer()) && !fights.rules().portal) {
            e.setCancelled(true);
            fights.refuse(e.getPlayer(), "gecit-yok");
        }
    }

    /** Yasaksa inci bosa harcanmasin. */
    @EventHandler(priority = EventPriority.LOW)
    public void onPearl(PlayerInteractEvent e) {
        if (e.getMaterial() == Material.ENDER_PEARL && (e.getAction() == Action.RIGHT_CLICK_AIR || e.getAction() == Action.RIGHT_CLICK_BLOCK) && !fights.rules().pearl && in(e.getPlayer())) {
            e.setUseItemInHand(Event.Result.DENY);
            fights.refuse(e.getPlayer(), "inci-yok");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDetonate(PlayerInteractEvent e) {
        Block b = e.getClickedBlock();
        if (b == null || e.getAction() != Action.RIGHT_CLICK_BLOCK || e.useInteractedBlock() == Event.Result.DENY) {
            return;
        }
        String type = b.getType().name();
        if (type.equals("RESPAWN_ANCHOR") || type.endsWith("_BED")) {
            blast = new Strike(e.getPlayer().getUniqueId(), b.getLocation());
        }
    }
}
