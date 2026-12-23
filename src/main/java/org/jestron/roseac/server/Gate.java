package org.jestron.roseac.server;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.compat.Sched;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Kapidaki denetim: bakim modu ve giris saldirisinda yeni hesaplarin durdurulmasi. */
public final class Gate {

    private static final long WINDOW = 10_000L;
    /** Acilistan hemen sonra herkes birden girer. */
    private static final long GRACE = 120_000L;
    private static final long QUIET = 300_000L;

    private final RoseAC plugin;
    private final long started = System.currentTimeMillis();
    private volatile boolean closed;
    private volatile String reason;
    private volatile long newcomersUntil;
    /** Bakimda girebilecekler: izni son girislerinde goruldu. */
    private final Set<String> staff = new HashSet<>();
    private final Deque<Long> fresh = new ArrayDeque<>();
    private long lastAlarm;

    public Gate(RoseAC plugin) {
        this.plugin = plugin;
        this.closed = plugin.state().flag("kapi.acik");
        this.reason = plugin.state().text("kapi.sebep");
        this.staff.addAll(plugin.state().list("kapi.yetkililer"));
    }

    public boolean closed() {
        return closed;
    }

    public String reason() {
        return reason.isEmpty() ? plugin.messages().plain("bakim.varsayilan-sebep") : reason;
    }

    /** Yeni hesaplar durdurulduysa kalan sure (ms), yoksa 0. */
    public long newcomersFor() {
        return Math.max(0, newcomersUntil - System.currentTimeMillis());
    }

    public void stopNewcomers(long ms) {
        newcomersUntil = ms <= 0 ? 0 : System.currentTimeMillis() + ms;
    }

    /** Ana is parcaciginda. @return atilan oyuncu sayisi */
    public int maintenance(boolean on, String why) {
        reason = why == null ? "" : why;
        closed = on;
        plugin.state().set("kapi.acik", on);
        plugin.state().set("kapi.sebep", reason);
        int n = 0;
        if (on) {
            String text = plugin.messages().text("bakim.mesaj", "sebep", reason());
            for (Player p : new ArrayList<>(Bukkit.getOnlinePlayers())) {
                if (!p.hasPermission("roseac.bakim")) {
                    n++;
                    Sched.player(plugin, p, () -> p.kickPlayer(text));
                }
            }
        }
        return n;
    }

    /** Giriste iznini hatirlar: giris denetimi sirasinda oyuncu nesnesi henuz yoktur. */
    public void joined(Player p) {
        String id = p.getUniqueId().toString();
        boolean may = p.hasPermission("roseac.bakim");
        synchronized (staff) {
            if (may ? staff.add(id) : staff.remove(id)) {
                List<String> all = new ArrayList<>(staff);
                plugin.state().set("kapi.yetkililer", all);
            }
        }
    }

    /**
     * Giris is parcaciginda cagrilir.
     *
     * @return atilma metni; girebilirse null
     */
    public String check(UUID id) {
        if (closed && !allowed(id)) {
            return plugin.messages().text("bakim.mesaj", "sebep", reason());
        }
        int limit = plugin.settings().joinFlood;
        if (limit <= 0 && newcomersFor() == 0) {
            return null;
        }
        OfflinePlayer p = Bukkit.getOfflinePlayer(id);
        if (p.hasPlayedBefore() || p.isOp()) {
            return null;
        }
        long now = System.currentTimeMillis();
        if (limit > 0 && now - started > GRACE) {
            int count;
            boolean alarm;
            synchronized (fresh) {
                fresh.add(now);
                while (now - fresh.peek() > WINDOW) {
                    fresh.poll();
                }
                count = fresh.size();
                alarm = count >= limit && now - lastAlarm > QUIET;
                if (alarm) {
                    lastAlarm = now;
                }
            }
            if (alarm) {
                plugin.alerts().staff(plugin.messages().text("izleme.saldiri", "adet", count));
                plugin.discord().flood(count);
            }
        }
        return newcomersFor() > 0 ? plugin.messages().text("bakim.yeni-hesap") : null;
    }

    /** Bakimda da girebilen yetkili mi. */
    public boolean allowed(UUID id) {
        synchronized (staff) {
            if (staff.contains(id.toString())) {
                return true;
            }
        }
        return Bukkit.getOfflinePlayer(id).isOp();
    }
}
