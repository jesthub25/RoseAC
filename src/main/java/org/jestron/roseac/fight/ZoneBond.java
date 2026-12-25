package org.jestron.roseac.fight;

import org.bukkit.Location;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Array;
import java.lang.reflect.Method;
import java.util.logging.Logger;

/** WorldGuard: bir yerde pvp kapali mi (bolgeler ve __global__ birlikte). Bayrak hic konmamissa cevap bostur: pvp serbest. */
final class ZoneBond extends Bond {

    private Method adapt;
    private Method query;
    private Method state;
    private Object container;
    private Object flags;

    ZoneBond(Logger log) {
        super("WorldGuard", log);
    }

    @Override
    void bind(Plugin p) throws ReflectiveOperationException {
        ClassLoader l = p.getClass().getClassLoader();
        Class<?> guard = Class.forName("com.sk89q.worldguard.WorldGuard", true, l);
        Object platform = method(guard, "getPlatform").invoke(guard.getMethod("getInstance").invoke(null));
        container = method(Class.forName("com.sk89q.worldguard.internal.platform.WorldGuardPlatform", true, l), "getRegionContainer").invoke(platform);
        query = method(Class.forName("com.sk89q.worldguard.protection.regions.RegionContainer", true, l), "createQuery");
        adapt = method(Class.forName("com.sk89q.worldedit.bukkit.BukkitAdapter", true, l), "adapt", Location.class);
        Class<?> flag = Class.forName("com.sk89q.worldguard.protection.flags.StateFlag", true, l);
        flags = Array.newInstance(flag, 1);
        Array.set(flags, 0, Class.forName("com.sk89q.worldguard.protection.flags.Flags", true, l).getField("PVP").get(null));
        state = method(query.getReturnType(), "queryState", adapt.getReturnType(), Class.forName("com.sk89q.worldguard.protection.association.RegionAssociable", true, l), flags.getClass());
    }

    /** Bu yerde oyuncular dovusemiyor. */
    boolean safe(Location at) {
        Plugin p = on();
        if (p == null || at == null || at.getWorld() == null) {
            return false;
        }
        try {
            return "DENY".equals(String.valueOf(state.invoke(query.invoke(container), adapt.invoke(null, at), null, flags)));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            fail(p, e);
            return false;
        }
    }
}
