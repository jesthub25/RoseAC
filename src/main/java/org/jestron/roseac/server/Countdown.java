package org.jestron.roseac.server;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.compat.Compat;
import org.jestron.roseac.compat.Sched;

import java.util.Arrays;
import java.util.List;

/** Geri sayimli kapatma: oyuncular onceden uyarilir. */
public final class Countdown {

    private static final List<Integer> MARKS = Arrays.asList(1800, 900, 600, 300, 180, 120, 60, 30, 15, 10, 5, 4, 3, 2, 1);

    private final RoseAC plugin;
    private Sched.Task task;
    private int left;
    private boolean restart;
    private String reason = "";

    public Countdown(RoseAC plugin) {
        this.plugin = plugin;
    }

    public synchronized boolean running() {
        return task != null;
    }

    public synchronized int left() {
        return task == null ? 0 : left;
    }

    public synchronized void start(int seconds, boolean restart, String reason) {
        cancel();
        this.left = Math.max(1, seconds);
        this.restart = restart;
        this.reason = reason;
        if (!MARKS.contains(left)) {
            announce();
        }
        task = Sched.timer(plugin, this::tick, 1, 20);
    }

    /** @return iptal edilecek bir sayim var miydi */
    public synchronized boolean cancel() {
        if (task == null) {
            return false;
        }
        task.cancel();
        task = null;
        return true;
    }

    private void tick() {
        synchronized (this) {
            if (task == null) {
                return;
            }
            if (left > 0) {
                if (MARKS.contains(left)) {
                    announce();
                }
                left--;
                return;
            }
            cancel();
        }
        plugin.getLogger().info(restart ? "Geri sayım bitti, sunucu yeniden başlatılıyor." : "Geri sayım bitti, sunucu kapatılıyor.");
        if (restart) {
            Bukkit.spigot().restart();
        } else {
            Bukkit.shutdown();
        }
    }

    public static String time(int s) {
        return s >= 60 && s % 60 == 0 ? s / 60 + " dakika" : s > 60 ? s / 60 + " dk " + s % 60 + " sn" : s + " saniye";
    }

    private void announce() {
        String key = restart ? "kapatma.yeniden" : "kapatma.kapat";
        String chat = plugin.messages().text(key, "sure", time(left), "sebep", reason.isEmpty() ? "" : " (" + reason + ")");
        Bukkit.broadcastMessage(chat);
        if (left <= 10 || left == 60 || left == 30) {
            String title = plugin.messages().text("kapatma.ekran", "sure", time(left));
            for (Player p : Bukkit.getOnlinePlayers()) {
                p.sendTitle(title, plugin.messages().text(restart ? "kapatma.alt-yeniden" : "kapatma.alt-kapat"), 0, 30, 10);
                Compat.sound(p, "block.note_block.pling", 0.7f, left <= 5 ? 1.6f : 1f);
            }
        }
    }
}
