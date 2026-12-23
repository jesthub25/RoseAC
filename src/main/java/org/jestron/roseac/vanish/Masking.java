package org.jestron.roseac.vanish;

import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;

/** Komut satirinda gizli yetkilinin adini tanir. */
final class Masking {

    private Masking() {
    }

    /** "/essentials:msg Ali selam" -> "msg" */
    static String label(String line) {
        String s = line.trim();
        int space = s.indexOf(' ');
        String l = (space < 0 ? s : s.substring(0, space)).replaceFirst("^/", "").toLowerCase(Locale.ROOT);
        return l.substring(l.indexOf(':') + 1);
    }

    /** Komuttan sonraki ilk kelime; yoksa bos. */
    static String target(String line) {
        String[] w = line.trim().split("\\s+", 3);
        return w.length < 2 ? "" : w[1];
    }

    /**
     * Gizli yetkiliye yonelen komutta adi, hic kimsenin tasimadigi bir ada cevirir: komutu calistiran eklenti
     * kendi "oyuncu bulunamadi" cevabini verir, cevrimdisi birinden ayirt edilemez.
     *
     * @return degisen satir; ilgisizse null
     */
    static String mask(String line, Set<String> commands, Predicate<String> hidden) {
        String name = target(line);
        if (name.isEmpty() || !commands.contains(label(line)) || !hidden.test(name)) {
            return null;
        }
        String s = line.trim();
        int at = s.indexOf(name, s.indexOf(' '));
        return s.substring(0, at) + nobody(name) + s.substring(at + name.length());
    }

    /** Oyuncu adlarinda nokta olmaz; uzunluk 16'yi asmaz ki sunucu adi gecerli sayip "bulunamadi" desin. */
    static String nobody(String name) {
        return (name.length() < 16 ? name : name.substring(0, 15)) + ".";
    }
}
