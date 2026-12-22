package org.jestron.roseac.discord;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;

/** Discord'dan gelen konsol komutunun kurallari ve konsol ciktisinin temizligi. */
final class Policy {

    private static final Pattern COLOR = Pattern.compile("[\u00a7\u007f](?:#[0-9a-fA-F]{6}|x(?:[\u00a7\u007f][0-9a-fA-F]){6}|[0-9a-zA-Z])|\u001b\\[[0-9;?]*[ -/]*[@-~]");
    private static final Pattern IP = Pattern.compile("(?<![\\d.])(?:(?:25[0-5]|2[0-4]\\d|1?\\d?\\d)\\.){3}(?:25[0-5]|2[0-4]\\d|1?\\d?\\d)(?![\\d.])(?::\\d{1,5})?");
    private static final Pattern IP6 = Pattern.compile("\\[(?:[0-9a-fA-F]{0,4}:){2,7}[0-9a-fA-F]{0,4}(?:%\\w+)?](?::\\d{1,5})?");

    private Policy() {
    }

    /** Bastaki / ve bosluklar atilir, satir sonlari komut ayiramaz. */
    static String clean(String command) {
        return command.replaceAll("[\\p{Cntrl}]+", " ").trim().replaceFirst("^/+", "").trim();
    }

    /**
     * Komutun kendisi ve "execute ... run X" gibi icine gizlenenler: ad alani atilmis, takma adlar asil adina cevrilmis.
     *
     * @param real takma adin asil komutu
     */
    static List<String> names(String command, UnaryOperator<String> real) {
        List<String> out = new ArrayList<>();
        String[] p = clean(command).split("\\s+");
        for (int i = 0; i < p.length; i++) {
            if (i == 0 || p[i - 1].equalsIgnoreCase("run")) {
                String n = bare(p[i]);
                out.add(n);
                String r = real.apply(n);
                if (r != null && !bare(r).equals(n)) {
                    out.add(bare(r));
                }
            }
        }
        return out;
    }

    private static String bare(String label) {
        String n = label.toLowerCase(Locale.ROOT).replaceFirst("^/+", "");
        return n.substring(n.indexOf(':') + 1);
    }

    /**
     * Listedeki bir kural komuta uyuyor mu. Kural tek kelimeyse komutun adi, "lp user" gibi birden fazla kelimeyse komutun basi karsilastirilir.
     */
    static String match(String command, List<String> names, Collection<String> rules) {
        String line = clean(command).toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        line = line.replaceFirst("^[^ :]+:", "") + " ";
        for (String raw : rules) {
            String r = clean(raw).toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
            if (r.isEmpty()) {
                continue;
            }
            if (r.contains(" ") ? line.startsWith(r + " ") || line.contains(" run " + r + " ") : names.contains(r)) {
                return r;
            }
        }
        return null;
    }

    /** Renk kodlari ve gizli bilgiler atilir. */
    static String tidy(String s, boolean hideIp, Collection<String> secrets) {
        String t = COLOR.matcher(s).replaceAll("").replace("\r", "").replace("\t", "    ");
        for (String x : secrets) {
            if (x.length() > 5) {
                t = t.replace(x, "***");
            }
        }
        if (hideIp) {
            t = IP6.matcher(IP.matcher(t).replaceAll("***")).replaceAll("***");
        }
        return t;
    }

    /** Kod kutusunun icinde guvenle durur. */
    static String box(String s) {
        return "```\n" + s.replace("```", "`\u200b``") + "\n```";
    }
}
