package org.jestron.roseac.compat;

import org.bukkit.block.Block;
import org.bukkit.entity.Player;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/** 1.16'da Bukkit kirma hizi vermedigi icin oyunun kendi hesabina yansima ile ulasir. */
final class NmsBreak {

    private static Method handle;
    private static Method worldHandle;
    private static Method blockState;
    private static Method damage;
    private static Constructor<?> position;
    private static boolean broken;

    private NmsBreak() {
    }

    static float speed(Block block, Player p) {
        if (broken) {
            return -1;
        }
        try {
            if (handle == null) {
                init(block, p);
            }
            Object world = worldHandle.invoke(block.getWorld());
            Object pos = position.newInstance(block.getX(), block.getY(), block.getZ());
            Object state = blockState.invoke(world, pos);
            return (Float) damage.invoke(state, handle.invoke(p), world, pos);
        } catch (ReflectiveOperationException | RuntimeException e) {
            broken = true;
            return -1;
        }
    }

    private static void init(Block block, Player p) throws ReflectiveOperationException {
        Method h = p.getClass().getMethod("getHandle");
        String pkg = h.getReturnType().getPackage().getName();
        Class<?> human = Class.forName(pkg + ".EntityHuman");
        Class<?> access = Class.forName(pkg + ".IBlockAccess");
        Class<?> pos = Class.forName(pkg + ".BlockPosition");
        Class<?> state = Class.forName(pkg + ".IBlockData");
        worldHandle = block.getWorld().getClass().getMethod("getHandle");
        position = pos.getConstructor(int.class, int.class, int.class);
        blockState = Class.forName(pkg + ".World").getMethod("getType", pos);
        for (Class<?> c = state; c != null && damage == null; c = c.getSuperclass()) {
            for (Method m : c.getDeclaredMethods()) {
                Class<?>[] a = m.getParameterTypes();
                if (m.getReturnType() == float.class && !Modifier.isStatic(m.getModifiers()) && a.length == 3
                        && a[0] == human && a[1] == access && a[2] == pos) {
                    m.setAccessible(true);
                    damage = m;
                    break;
                }
            }
        }
        if (damage == null) {
            throw new NoSuchMethodException("getDamage");
        }
        handle = h;
    }
}
