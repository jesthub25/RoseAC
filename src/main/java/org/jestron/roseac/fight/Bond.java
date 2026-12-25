package org.jestron.roseac.fight;

import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.logging.Logger;

/**
 * Kurulu olmayabilen bir eklentiye yansimayla baglanti. Eklenti yenilenince yeniden kurulur; uymayan surumde bir kez
 * uyarilir ve o eklenti yok sayilir.
 */
abstract class Bond {

    private static final class Link {
        final Plugin plugin;
        final boolean works;

        Link(Plugin plugin, boolean works) {
            this.plugin = plugin;
            this.works = works;
        }
    }

    final String name;
    private final Logger log;
    private volatile Link link;

    Bond(String name, Logger log) {
        this.name = name;
        this.log = log;
    }

    /** Gereken metotlari bulur. */
    abstract void bind(Plugin p) throws ReflectiveOperationException;

    /** @return calisir durumdaki eklenti; yoksa ya da uymuyorsa null */
    final Plugin on() {
        Plugin p = Bukkit.getPluginManager().getPlugin(name);
        if (p == null || !p.isEnabled()) {
            return null;
        }
        Link l = link;
        if (l == null || l.plugin != p) {
            synchronized (this) {
                l = link;
                if (l == null || l.plugin != p) {
                    boolean works = true;
                    try {
                        bind(p);
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                        works = false;
                        complain(e);
                    }
                    l = link = new Link(p, works);
                }
            }
        }
        return l.works ? p : null;
    }

    final void fail(Plugin p, Throwable e) {
        link = new Link(p, false);
        complain(e);
    }

    private void complain(Throwable e) {
        log.warning("Savaş sistemi " + name + " eklentisine bağlanamadı, o yokmuş gibi çalışacak: " + (e.getCause() == null ? e : e.getCause()));
    }

    static Method method(Class<?> c, String name, Class<?>... args) throws NoSuchMethodException {
        return c.getMethod(name, args);
    }
}
