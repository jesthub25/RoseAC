package org.jestron.roseac.server;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.jestron.roseac.RoseAC;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Yetkililerin oyun suresi, dakika dakika. Bes dakika kipirdamayan "aktif" sayilmaz. */
public final class Duty {

    private static final int IDLE = 5;
    private static final int SAVE = 5;

    /** Henuz yazilmamis dakikalar. */
    public static final class Shift {
        public final String uuid;
        public final String name;
        public int minutes;
        public int active;
        public int hidden;

        Shift(String uuid, String name) {
            this.uuid = uuid;
            this.name = name;
        }
    }

    /** Oyuncunun son yeri ve kac dakikadir kipirdamadigi. */
    private static final class Seen {
        double x;
        double y;
        double z;
        float yaw;
        int still;
    }

    private final RoseAC plugin;
    private final Map<UUID, Shift> shifts = new HashMap<>();
    private final Map<UUID, Seen> seen = new HashMap<>();
    private int beats;

    public Duty(RoseAC plugin) {
        this.plugin = plugin;
    }

    public static boolean staff(Player p) {
        return p.hasPermission(StaffChat.PERMISSION) || p.hasPermission("roseac.izle");
    }

    /** Dakikada bir. */
    public void minute() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (staff(p)) {
                count(p);
            }
        }
        seen.keySet().removeIf(id -> Bukkit.getPlayer(id) == null);
        if (++beats % SAVE == 0) {
            save();
        }
    }

    private void count(Player p) {
        Location l = p.getLocation();
        Seen s = seen.computeIfAbsent(p.getUniqueId(), k -> new Seen());
        boolean same = s.x == l.getX() && s.y == l.getY() && s.z == l.getZ() && s.yaw == l.getYaw();
        s.still = same ? s.still + 1 : 0;
        s.x = l.getX();
        s.y = l.getY();
        s.z = l.getZ();
        s.yaw = l.getYaw();
        Shift t = shifts.computeIfAbsent(p.getUniqueId(), k -> new Shift(k.toString(), p.getName()));
        t.minutes++;
        t.active += s.still < IDLE ? 1 : 0;
        t.hidden += plugin.vanish().is(p) ? 1 : 0;
    }

    /** Biriken dakikalari yazar. */
    public void save() {
        if (!shifts.isEmpty()) {
            List<Shift> all = new ArrayList<>(shifts.values());
            shifts.clear();
            plugin.log().duty(all);
        }
    }
}
