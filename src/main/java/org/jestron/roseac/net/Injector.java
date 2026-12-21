package org.jestron.roseac.net;

import io.netty.channel.Channel;
import org.bukkit.entity.Player;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.function.Consumer;

/** Oyuncunun netty kanalini bulur. Alan adlarina degil turlerine bakar. */
public final class Injector {

    private Injector() {
    }

    public static Connection inject(Player p, Consumer<Throwable> errors) throws ReflectiveOperationException {
        Object handle = p.getClass().getMethod("getHandle").invoke(p);
        Object listener = find(handle, "PlayerConnection", "ServerGamePacketListenerImpl");
        Object network = find(listener, "NetworkManager", "Connection");
        Channel channel = null;
        for (Class<?> c = network.getClass(); c != null && channel == null; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (Channel.class.isAssignableFrom(f.getType()) && !Modifier.isStatic(f.getModifiers())) {
                    f.setAccessible(true);
                    channel = (Channel) f.get(network);
                    break;
                }
            }
        }
        if (channel == null) {
            throw new NoSuchFieldException("netty kanali");
        }
        return Connection.attach(channel, p.getEntityId(), errors);
    }

    private static Object find(Object o, String... types) throws ReflectiveOperationException {
        if (o == null) {
            throw new NoSuchFieldException(types[0]);
        }
        for (Class<?> c = o.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) {
                    continue;
                }
                for (String t : types) {
                    if (f.getType().getSimpleName().equals(t)) {
                        f.setAccessible(true);
                        Object v = f.get(o);
                        if (v != null) {
                            return v;
                        }
                    }
                }
            }
        }
        throw new NoSuchFieldException(types[0]);
    }
}
