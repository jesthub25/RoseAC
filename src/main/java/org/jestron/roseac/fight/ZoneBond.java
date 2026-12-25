package org.jestron.roseac.fight;

import org.bukkit.Location;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Array;
import java.lang.reflect.Method;
import java.util.logging.Logger;

/** WorldGuard: bir yerde pvp kapali mi (bolgeler, __global__ ve varsayilan birlikte). */
final class ZoneBond extends Bond {

    private Method adapt;
    private Method query;
    private Method test;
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
        test = method(query.getReturnType(), "testState", adapt.getReturnType(), Class.forName("com.sk89q.worldguard.protection.association.RegionAssociable", true, l), flags.getClass());
    }

    String trace(Location at) {
        StringBuilder b = new StringBuilder();
        try {
            Object q = query.invoke(container), w = adapt.invoke(null, at);
            b.append(w).append(" test=").append(test.invoke(q, w, null, flags)).append(" m=").append(test);
            for (Method m : q.getClass().getMethods()) {
                if (m.getName().matches("queryState|queryValue|getApplicableRegions|testState")) {
                    b.append("\n   ").append(m);
                    try {
                        if (m.getParameterCount() == 1) {
                            Object set = m.invoke(q, w);
                            b.append(" -> ").append(set).append(" ").append(set.getClass().getMethod("size").invoke(set));
                        } else if (m.getParameterCount() == 3) {
                            b.append(" -> ").append(m.invoke(q, w, null, m.getName().equals("queryValue") ? Array.get(flags, 0) : flags));
                        }
                    } catch (ReflectiveOperationException | RuntimeException e) {
                        b.append(" !! ").append(e).append(" ").append(e.getCause());
                    }
                }
            }
        } catch (ReflectiveOperationException e) {
            b.append(e).append(e.getCause());
        }
        return b.toString();
    }

    /** Bu yerde oyuncular dovusemiyor. */
    boolean safe(Location at) {
        Plugin p = on();
        if (p == null || at == null || at.getWorld() == null) {
            return false;
        }
        try {
            return Boolean.FALSE.equals(test.invoke(query.invoke(container), adapt.invoke(null, at), null, flags));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            fail(p, e);
            return false;
        }
    }
}
