package org.jestron.roseac.compat;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.lang.reflect.Method;
import java.util.function.Consumer;

/** Zamanlayici: normal sunucularda Bukkit, Folia'da bolge zamanlayicilari. */
public final class Sched {

    public static final boolean FOLIA = folia();

    private Sched() {
    }

    private static boolean folia() {
        try {
            Class.forName("io.papermc.paper.threadedregions.RegionizedServer");
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    /** Iptal edilebilir gorev. */
    public interface Task {
        void cancel();
    }

    private static Task wrap(BukkitTask t) {
        return t::cancel;
    }

    private static Task wrapFolia(Object task) {
        return () -> {
            try {
                Method m = Class.forName("io.papermc.paper.threadedregions.scheduler.ScheduledTask").getMethod("cancel");
                m.invoke(task);
            } catch (ReflectiveOperationException ignored) {
                // Gorev zaten bitmis
            }
        };
    }

    private static Object global() throws ReflectiveOperationException {
        return Bukkit.class.getMethod("getGlobalRegionScheduler").invoke(null);
    }

    private static final String PKG = "io.papermc.paper.threadedregions.scheduler.";

    public static Task timer(Plugin plugin, Runnable r, long delay, long period) {
        if (!FOLIA) {
            return wrap(Bukkit.getScheduler().runTaskTimer(plugin, r, delay, period));
        }
        try {
            Method m = Class.forName(PKG + "GlobalRegionScheduler").getMethod("runAtFixedRate", Plugin.class, Consumer.class, long.class, long.class);
            return wrapFolia(m.invoke(global(), plugin, (Consumer<Object>) t -> r.run(), Math.max(1, delay), Math.max(1, period)));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Oyuncunun bulundugu is parcaciginda her tik calisir. */
    public static Task playerTimer(Plugin plugin, Player p, Runnable r) {
        return playerTimer(plugin, p, r, 1);
    }

    private static Task playerTimer(Plugin plugin, Player p, Runnable r, long period) {
        try {
            Object s = Player.class.getMethod("getScheduler").invoke(p);
            Method m = Class.forName(PKG + "EntityScheduler").getMethod("runAtFixedRate", Plugin.class, Consumer.class, Runnable.class, long.class, long.class);
            return wrapFolia(m.invoke(s, plugin, (Consumer<Object>) t -> r.run(), null, 1L, period));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Oyuncunun is parcaciginda verilen aralikla calisir; iptal edilene kadar surer. */
    public static Task repeat(Plugin plugin, Player p, Runnable r, long period) {
        if (!FOLIA) {
            return wrap(Bukkit.getScheduler().runTaskTimer(plugin, r, 1, period));
        }
        return playerTimer(plugin, p, r, period);
    }

    /** Oyuncuya dokunan isi dogru is parcaciginda calistirir. */
    public static void player(Plugin plugin, Player p, Runnable r) {
        if (!FOLIA) {
            if (Bukkit.isPrimaryThread()) {
                r.run();
            } else if (plugin.isEnabled()) {
                Bukkit.getScheduler().runTask(plugin, r);
            }
            return;
        }
        try {
            Object s = Player.class.getMethod("getScheduler").invoke(p);
            Class.forName(PKG + "EntityScheduler").getMethod("run", Plugin.class, Consumer.class, Runnable.class)
                    .invoke(s, plugin, (Consumer<Object>) t -> r.run(), null);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Bir sonraki tikte, genel is parcaciginda. */
    public static void later(Plugin plugin, Runnable r, long delay) {
        if (!plugin.isEnabled()) {
            return;
        }
        if (!FOLIA) {
            Bukkit.getScheduler().runTaskLater(plugin, r, delay);
            return;
        }
        try {
            Class.forName(PKG + "GlobalRegionScheduler").getMethod("runDelayed", Plugin.class, Consumer.class, long.class)
                    .invoke(global(), plugin, (Consumer<Object>) t -> r.run(), Math.max(1, delay));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
