package org.jestron.roseac.violation;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.api.RoseFlagEvent;
import org.jestron.roseac.check.Category;
import org.jestron.roseac.check.CheckConfig;
import org.jestron.roseac.check.CheckType;
import org.jestron.roseac.data.PlayerData;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** Isaretleri toplar: ihlal seviyesi, bildirim, kayit ve ceza tek yerden gecer. */
public final class Violations {

    private final RoseAC plugin;
    public final AtomicInteger total = new AtomicInteger();

    public Violations(RoseAC plugin) {
        this.plugin = plugin;
    }

    /**
     * @param weight ihlal seviyesine eklenecek miktar
     * @return hareket/vurus/blok engellenmeli mi
     */
    public boolean flag(PlayerData d, CheckType t, double weight, String detail) {
        CheckConfig c = plugin.checks().get(t);
        if (!c.enabled || d.closed || d.bypassed() || plugin.health().lagging()) {
            return false;
        }
        int i = t.ordinal();
        double vl = d.vl[i] + weight;
        if (RoseFlagEvent.getHandlerList().getRegisteredListeners().length > 0) {
            RoseFlagEvent e = new RoseFlagEvent(d.player, t.key(), weight, vl, detail);
            Bukkit.getPluginManager().callEvent(e);
            if (e.isCancelled()) {
                return false;
            }
        }
        d.vl[i] = c.punishment.equals("yok") || plugin.settings().onlyAlert ? Math.min(vl, c.punishAt * 2) : vl;
        d.flags[i]++;
        total.incrementAndGet();
        Record r = new Record(d, t, vl, c, detail, plugin.health().tps());
        plugin.alerts().alert(d, t, c, r);
        if (vl >= c.alertAt) {
            plugin.log().violation(r);
        }
        boolean silent = plugin.settings().onlyAlert;
        if (!silent && vl >= c.punishAt && !c.punishment.equals("yok")) {
            d.vl[i] = 0;
            plugin.punisher().punish(d, t, c.punishment, r);
        } else if (t.category == Category.SAVAS) {
            String all = silent || c.punishment.equals("yok") || !plugin.checks().together ? null : Together.combat(d.vl, plugin.checks());
            if (all != null) {
                for (CheckType x : CheckType.ALL) {
                    if (x.category == Category.SAVAS) {
                        d.vl[x.ordinal()] = 0;
                    }
                }
                plugin.punisher().punish(d, t, c.punishment, new Record(d, t, vl, c, all, plugin.health().tps()));
            }
        }
        suggest(d, t);
        return c.block && !silent;
    }

    /** Kesin olmayan belirtiler birikince yetkililere hile kontrolu onerilir. */
    private void suggest(PlayerData d, CheckType t) {
        long now = System.currentTimeMillis();
        if (!plugin.settings().suggest || t.category == Category.HAREKET || t.category == Category.BLOK || now - d.suggested < 1_800_000L) {
            return;
        }
        List<String> signs = Together.signs(d.vl, plugin.checks());
        if (signs.isEmpty()) {
            return;
        }
        d.suggested = now;
        plugin.alerts().suggest(d.name, signs);
        plugin.discord().suggest(d.name, d.id.toString(), signs);
    }

    /** Bir isaretin butun baglami; baska is parcaciklarinda da okunabilir. */
    public static final class Record {
        public final long time = System.currentTimeMillis();
        public final String player;
        public final String uuid;
        public final String check;
        public final String description;
        public final double vl;
        public final double limit;
        public final String punishment;
        public final String detail;
        public final int ping;
        public final double tps;
        public final int protocol;
        public final String world;
        public final int x;
        public final int y;
        public final int z;
        /** Isaret anindaki kesin konum; elle verilen cezada null. */
        public final Location place;
        public final double health;
        public final GameMode mode;
        public final String brand;
        /** Oyuncunun bu oturumdaki butun isaretleri. */
        public final int flags;

        /** Yetkilinin elle verdigi ceza: olcum yok. */
        Record(String player, String uuid, String by, String duration) {
            this.player = player;
            this.uuid = uuid;
            this.check = by;
            this.description = "";
            this.vl = 0;
            this.limit = 0;
            this.punishment = "";
            this.detail = duration;
            this.ping = 0;
            this.tps = 0;
            this.protocol = 0;
            this.world = "?";
            this.x = 0;
            this.y = 0;
            this.z = 0;
            this.place = null;
            this.health = 0;
            this.mode = GameMode.SURVIVAL;
            this.brand = "?";
            this.flags = 0;
        }

        Record(PlayerData d, CheckType t, double vl, CheckConfig c, String detail, double tps) {
            this.player = d.name;
            this.uuid = d.id.toString();
            this.check = t.display();
            this.description = t.description;
            this.vl = vl;
            this.limit = c.punishAt;
            this.punishment = c.punishment;
            this.detail = detail;
            this.ping = d.ping();
            this.tps = tps;
            this.protocol = d.protocol;
            Location l = d.player.getLocation();
            this.world = l.getWorld() == null ? "?" : l.getWorld().getName();
            this.x = l.getBlockX();
            this.y = l.getBlockY();
            this.z = l.getBlockZ();
            this.place = l.clone();
            this.health = d.player.getHealth();
            this.mode = d.player.getGameMode();
            this.brand = d.brand == null ? "?" : ChatColor.stripColor(d.brand);
            int n = 0;
            for (int f : d.flags) {
                n += f;
            }
            this.flags = n;
        }
    }
}
