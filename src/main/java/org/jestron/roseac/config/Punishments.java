package org.jestron.roseac.config;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Logger;

/** cezalar.yml: ceza tanimlari, kademeli ceza ve ban dalgasi. */
public final class Punishments {

    public enum Kind { KICK, BAN, KOMUT }

    /** Bir ceza tanimi. */
    public static final class Punishment {
        public String name;
        public Kind kind;
        /** Milisaniye; 0 = suresiz. */
        public long duration;
        public String reason;
        public List<String> commands;
        public boolean announce;
    }

    private final Map<String, Punishment> all = new LinkedHashMap<>();
    public final boolean escalate;
    public final String escalateFrom;
    public final int escalateCount;
    public final int escalateDays;
    public final String escalateTo;
    public final boolean wave;
    public final int waveMinutes;
    /** Yetkili islemlerinin konsol komutlari; bossa sunucunun kendi atma/ban sistemi. */
    public final List<String> kickCommands;
    public final List<String> banCommands;
    public final List<String> unbanCommands;

    private Punishments(YamlConfiguration y, Logger log) {
        ConfigurationSection s = y.getConfigurationSection("cezalar");
        if (s != null) {
            for (String name : s.getKeys(false)) {
                ConfigurationSection c = s.getConfigurationSection(name);
                if (c == null) {
                    continue;
                }
                Punishment p = new Punishment();
                p.name = name.toLowerCase(Locale.ROOT);
                String kind = c.getString("tur", "kick").toLowerCase(Locale.ROOT);
                p.kind = kind.equals("ban") ? Kind.BAN : kind.equals("komut") ? Kind.KOMUT : Kind.KICK;
                p.duration = duration(c.getString("sure", "0"));
                p.reason = c.getString("sebep", "Hile kullanımı");
                p.commands = c.getStringList("komutlar");
                p.announce = c.getBoolean("duyuru");
                all.put(p.name, p);
            }
        }
        escalate = y.getBoolean("kademeli.aktif");
        escalateFrom = y.getString("kademeli.ceza", "kick").toLowerCase(Locale.ROOT);
        escalateCount = Math.max(1, y.getInt("kademeli.adet", 3));
        escalateDays = Math.max(1, y.getInt("kademeli.gun", 7));
        escalateTo = y.getString("kademeli.sonraki", "gecici-ban").toLowerCase(Locale.ROOT);
        wave = y.getBoolean("ban-dalgasi.aktif");
        waveMinutes = Math.max(1, y.getInt("ban-dalgasi.dakika", 60));
        kickCommands = y.getStringList("yetkili.at-komutlari");
        banCommands = y.getStringList("yetkili.ban-komutlari");
        unbanCommands = y.getStringList("yetkili.af-komutlari");
        if (escalate && !all.containsKey(escalateTo)) {
            log.warning("cezalar.yml: kademeli.sonraki tanımsız: " + escalateTo);
        }
    }

    public static Punishments load(JavaPlugin plugin) throws IOException, InvalidConfigurationException {
        return new Punishments(ConfigFile.load(plugin, "cezalar.yml"), plugin.getLogger());
    }

    public Punishment get(String name) {
        return name == null ? null : all.get(name.toLowerCase(Locale.ROOT));
    }

    /** yok + tanimli butun cezalar. */
    public List<String> names() {
        List<String> out = new ArrayList<>();
        out.add("yok");
        out.addAll(all.keySet());
        return out;
    }

    /** 30s, 10m, 2h, 7d, 1w, 1d12h; "3 gün", "12 saat" gibi yazimlar da olur. Gecersiz ya da 0 ise 0. */
    public static long duration(String text) {
        String s = text.trim().toLowerCase(Locale.ROOT).replace(" ", "").replaceAll("(?<=\\d)(saniye|sn)", "s").replaceAll("(?<=\\d)(dakika|dk)", "m")
                .replaceAll("(?<=\\d)(saat|sa)", "h").replaceAll("(?<=\\d)(gün|gun|g)", "d").replaceAll("(?<=\\d)(hafta|hf)", "w");
        long total = 0, n = 0;
        boolean digits = false;
        for (char c : s.toCharArray()) {
            if (c >= '0' && c <= '9') {
                n = n * 10 + c - '0';
                digits = true;
                continue;
            }
            if (!digits) {
                return 0;
            }
            long unit = c == 's' ? 1000L : c == 'm' ? 60_000L : c == 'h' ? 3_600_000L : c == 'd' ? 86_400_000L : c == 'w' ? 604_800_000L : 0;
            if (unit == 0) {
                return 0;
            }
            total += n * unit;
            n = 0;
            digits = false;
        }
        return total;
    }

    /** Yasak suresi: 7d gibi, yalniz sayi gun, 0/suresiz = suresiz (0). @return anlasilmazsa -1 */
    public static long length(String text) {
        String s = text == null ? "" : text.trim().toLowerCase(Locale.ROOT);
        if (Arrays.asList("0", "süresiz", "suresiz", "kalici", "kalıcı", "perm", "sinirsiz").contains(s)) {
            return 0;
        }
        long ms = duration(s.matches("\\d{1,5}") ? s + "d" : s);
        return ms > 0 ? ms : -1;
    }

    /** Ban eklentilerinin anladigi yazim: 7d, 1d12h, 45m; suresizse bos. */
    public static String brief(long ms) {
        long s = ms / 1000;
        StringBuilder b = new StringBuilder();
        long[] size = {86_400, 3600, 60, 1};
        for (int i = 0; i < size.length; i++) {
            if (s >= size[i]) {
                b.append(s / size[i]).append("dhms".charAt(i));
                s %= size[i];
            }
        }
        return b.toString();
    }

    public static String format(long ms) {
        if (ms <= 0) {
            return "süresiz";
        }
        long m = ms / 60_000L;
        if (m < 1) {
            return ms / 1000 + " saniye";
        }
        if (m < 60) {
            return m + " dakika";
        }
        long d = m / 1440, h = m % 1440 / 60, rest = m % 60;
        return d > 0 ? d + " gün" + (h > 0 ? " " + h + " saat" : "") : h + " saat" + (rest > 0 ? " " + rest + " dakika" : "");
    }
}
