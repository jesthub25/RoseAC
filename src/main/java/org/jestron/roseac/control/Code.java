package org.jestron.roseac.control;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Sohbete yazilan AnyDesk kodunu tanir: 9 ya da 10 hane, bosluk, nokta ya da tireyle bolunmus olabilir; ya da ad@ad. */
public final class Code {

    private static final Pattern RUN = Pattern.compile("\\d(?:[ .\\-]?\\d)*");
    private static final Pattern ALIAS = Pattern.compile("(?i)(?<![\\w.@-])[a-z0-9][a-z0-9._-]{0,24}@ad(?![\\w-]|\\.\\w)");

    private Code() {
    }

    /** Birbirini izleyen rakamlar tek sayi sayilir; "saat 18 123456789" gibi karisirsa parcalarina da bakilir. */
    private static List<String> numbers(String text) {
        List<String> out = new ArrayList<>();
        Matcher m = RUN.matcher(text);
        while (m.find()) {
            String[] parts = m.group().split("[ .\\-]");
            out.add(String.join("", parts));
            if (parts.length > 1) {
                for (String p : parts) {
                    if (p.length() >= 9) {
                        out.add(p);
                    }
                }
            }
        }
        return out;
    }

    /** Adresler 0 ile baslamaz; 10 haneliler 4 milyari gecmez (5 ile baslayan 10 hane cep telefonudur). */
    private static boolean plausible(String d) {
        if (d.length() != 9 && d.length() != 10 || d.charAt(0) == '0' || d.length() == 10 && d.charAt(0) > '4') {
            return false;
        }
        return !d.matches("(\\d)\\1+") && !"1234567890".startsWith(d) && !"987654321".equals(d);
    }

    /** @return okunakli yazimiyla kod (123 456 789); yoksa null */
    public static String find(String text) {
        Matcher m = ALIAS.matcher(text);
        if (m.find()) {
            return m.group().toLowerCase(Locale.ROOT);
        }
        for (String n : numbers(text)) {
            if (plausible(n)) {
                return n.replaceAll("(?<=\\d)(?=(\\d{3})+$)", " ");
            }
        }
        return null;
    }

    /** Kod denemesi gibi duran en uzun sayinin hanesi; 5'ten kisaysa 0. */
    public static int digits(String text) {
        int n = 0;
        for (String s : numbers(text)) {
            n = Math.max(n, s.length());
        }
        return n < 5 ? 0 : n;
    }

    /** Kayda gecmeden once kodlar gizlenir. */
    public static String mask(String text) {
        String s = ALIAS.matcher(text).replaceAll("[AnyDesk kodu]");
        Matcher m = RUN.matcher(s);
        StringBuffer b = new StringBuffer();
        while (m.find()) {
            m.appendReplacement(b, find(m.group()) == null ? Matcher.quoteReplacement(m.group()) : "[AnyDesk kodu]");
        }
        return m.appendTail(b).toString();
    }
}
