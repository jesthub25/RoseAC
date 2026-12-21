package org.jestron.roseac.net;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Bir sinifin ornek alanlari, bildirim sirasiyla ve ture gore ayrilmis. Ad eslemesi gerektirmez. */
final class Fields {

    private static final ClassValue<Fields> CACHE = new ClassValue<Fields>() {
        @Override
        protected Fields computeValue(Class<?> type) {
            return new Fields(type);
        }
    };

    final Field[] ints;
    final Field[] shorts;
    final Field[] bytes;
    final Field[] longs;
    final Field[] floats;
    final Field[] doubles;
    final Field[] booleans;
    final Field[] objects;

    private Fields(Class<?> type) {
        List<Class<?>> chain = new ArrayList<>();
        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            chain.add(c);
        }
        Collections.reverse(chain);
        List<Field> i = new ArrayList<>(), s = new ArrayList<>(), by = new ArrayList<>(), l = new ArrayList<>(), f = new ArrayList<>();
        List<Field> d = new ArrayList<>(), b = new ArrayList<>(), o = new ArrayList<>();
        for (Class<?> c : chain) {
            for (Field x : c.getDeclaredFields()) {
                if (Modifier.isStatic(x.getModifiers()) || x.isSynthetic()) {
                    continue;
                }
                x.setAccessible(true);
                Class<?> t = x.getType();
                (t == int.class ? i : t == short.class ? s : t == byte.class ? by : t == long.class ? l : t == float.class ? f
                        : t == double.class ? d : t == boolean.class ? b : o).add(x);
            }
        }
        ints = i.toArray(new Field[0]);
        shorts = s.toArray(new Field[0]);
        bytes = by.toArray(new Field[0]);
        longs = l.toArray(new Field[0]);
        floats = f.toArray(new Field[0]);
        doubles = d.toArray(new Field[0]);
        booleans = b.toArray(new Field[0]);
        objects = o.toArray(new Field[0]);
    }

    static Fields of(Object o) {
        return CACHE.get(o.getClass());
    }

    static Fields of(Class<?> c) {
        return CACHE.get(c);
    }

    /** Yalnizca x,y,z iceren vektor sinifi mi (Vec3 / Vec3D). */
    static boolean isVec(Object o) {
        if (o == null) {
            return false;
        }
        Fields f = of(o);
        return f.doubles.length == 3 && f.ints.length == 0 && f.floats.length == 0;
    }

    /** Tam sayi x,y,z (BlockPos / BlockPosition / SectionPos). */
    static boolean isPos(Object o) {
        if (o == null) {
            return false;
        }
        Fields f = of(o);
        return f.ints.length == 3 && f.doubles.length == 0 && f.floats.length == 0 && f.objects.length == 0;
    }
}
