package org.jestron.roseac.violation;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Yururlukteki yasaklar bellekte: giris denetimi veritabanini beklemez. */
final class BanBook {

    private final Map<String, Ban> players = new ConcurrentHashMap<>();
    private final Map<String, Ban> names = new ConcurrentHashMap<>();
    private final Map<String, Ban> addresses = new ConcurrentHashMap<>();

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    synchronized void add(Ban b) {
        if (b.address()) {
            addresses.put(b.ip, b);
            return;
        }
        if (b.known()) {
            players.put(b.uuid, b);
        }
        names.put(key(b.name), b);
    }

    synchronized void remove(Ban b) {
        addresses.remove(b.ip, b);
        players.remove(b.uuid, b);
        names.remove(key(b.name), b);
    }

    /** Yururlukteki butun yasaklar, sirasiz. */
    synchronized Collection<Ban> all() {
        // Ayni adli iki kayit: adi degisen oyuncu yalniz kimliginden bulunur
        Set<Ban> out = Collections.newSetFromMap(new IdentityHashMap<>());
        out.addAll(players.values());
        out.addAll(names.values());
        out.addAll(addresses.values());
        return out;
    }

    private static boolean online(String uuid) {
        try {
            return UUID.fromString(uuid).version() == 4;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /**
     * Giren oyuncunun yasagi. Kimlik tutmazsa ada bakilir: kimligi bilinmeden yasaklanan ya da korsan sunucuda adinin
     * buyuk-kucuk harfini degistiren yakalanir. Iki farkli Mojang hesabi ise ayni kisi degildir (adi devralmis).
     */
    Ban player(String uuid, String name, long now) {
        Ban b = uuid == null ? null : players.get(uuid);
        if (b != null && b.active(now)) {
            return b;
        }
        b = names.get(key(name));
        if (b == null || !b.active(now) || uuid != null && b.known() && online(uuid) && online(b.uuid)) {
            return null;
        }
        return b;
    }

    /** Kimlik ilk kez ogrenildi. */
    synchronized void learn(Ban b, String uuid) {
        b.uuid = uuid;
        players.put(uuid, b);
    }

    Ban address(String ip, long now) {
        Ban b = ip == null ? null : addresses.get(ip);
        return b != null && b.active(now) ? b : null;
    }

    /** Ayni adresten yasaklanmis baska bir oyuncu; yoksa null. */
    Ban neighbour(String ip, String uuid, String name, long now) {
        if (ip == null || ip.isEmpty()) {
            return null;
        }
        for (Ban b : all()) {
            if (!b.address() && b.ip.equals(ip) && !b.uuid.equals(uuid) && !b.name.equalsIgnoreCase(name) && b.active(now)) {
                return b;
            }
        }
        return null;
    }

    /** Suresi dolanlari cikarir. @return cikarilanlar */
    List<Ban> expired(long now) {
        List<Ban> out = new ArrayList<>();
        for (Ban b : all()) {
            if (!b.active(now)) {
                out.add(b);
            }
        }
        out.forEach(this::remove);
        return out;
    }
}
