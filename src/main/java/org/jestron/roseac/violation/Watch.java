package org.jestron.roseac.violation;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.compat.Compat;
import org.jestron.roseac.compat.Sched;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** /roseac izle: yetkili izleyici modunda supheliyi takip eder; bitince eski yerine ve moduna doner. */
public final class Watch {

    private static final class Before {
        Location place;
        GameMode mode;
        boolean flying;
        boolean mayFly;
        /** Ucusu vanish vermisti. */
        boolean hidden;
    }

    private final RoseAC plugin;
    private final Map<UUID, Before> watching = new ConcurrentHashMap<>();

    public Watch(RoseAC plugin) {
        this.plugin = plugin;
    }

    public boolean active(Player p) {
        return watching.containsKey(p.getUniqueId());
    }

    public void start(Player p, Player target) {
        Before b = new Before();
        b.place = p.getLocation();
        b.mode = p.getGameMode();
        b.flying = p.isFlying();
        b.mayFly = p.getAllowFlight();
        b.hidden = plugin.vanish().is(p);
        // Ikinci bir oyuncuya gecilirse ilk yer korunur
        watching.putIfAbsent(p.getUniqueId(), b);
        p.setGameMode(GameMode.SPECTATOR);
        Location to = target.getLocation();
        Compat.teleport(p, to);
    }

    /** @return izliyor muydu */
    public boolean stop(Player p) {
        Before b = watching.remove(p.getUniqueId());
        if (b == null) {
            return false;
        }
        if (b.place.getWorld() != null && Bukkit.getWorld(b.place.getWorld().getUID()) != null) {
            Compat.teleport(p, b.place);
        }
        p.setGameMode(b.mode);
        boolean fly = b.mayFly && (!b.hidden || plugin.vanish().is(p) || b.mode == GameMode.CREATIVE || b.mode == GameMode.SPECTATOR);
        p.setAllowFlight(fly);
        p.setFlying(b.flying && fly);
        return true;
    }

    /** Cikan yetkili izleyici modunda kayitli kalmasin. Folia'da cikarken isinlanilamaz: girince geri alinir. */
    public void quit(Player p) {
        if (!Sched.FOLIA) {
            stop(p);
        }
    }

    public void join(Player p) {
        if (Sched.FOLIA && active(p)) {
            stop(p);
        }
    }

    public void close() {
        for (UUID id : watching.keySet()) {
            Player p = Bukkit.getPlayer(id);
            try {
                if (p != null) {
                    stop(p);
                }
            } catch (RuntimeException ignored) {
                // Folia kapanisinda baska bolgenin oyuncusu
            }
        }
        watching.clear();
    }
}
