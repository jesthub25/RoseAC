package org.jestron.roseac.config;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.logging.Logger;

/** vpn.yml */
public final class VpnRules {

    public enum Mode { KAPALI, UYAR, ENGELLE }

    public enum Act { GEC, UYAR, ENGELLE }

    public enum Spare { YOK, IP_API, IPHUB }

    /** Adres araligi: ilk {@code bits} biti ayni olanlar. */
    private static final class Range {
        byte[] address;
        int bits;
    }

    private static final long DAY = 86_400_000L;

    public final Mode mode;
    /** Anahtarlar hicbir yerde yazdirilmaz. */
    public final String key;
    public final Spare spare;
    public final String spareKey;
    public final Act proxy;
    public final Act hosting;
    /** Ilk girisinin ustunden bu kadar gecen sorulmaz (ms); 0 = herkes sorulur. */
    public final long veteran;
    public final int wait;
    public final long keep;
    public final String contact;
    private final List<Range> ranges = new ArrayList<>();
    private final List<String> providers = new ArrayList<>();

    VpnRules(YamlConfiguration y, Logger log) {
        mode = BanRules.pick(y, "mod", Mode.UYAR, "vpn.yml", log);
        key = y.getString("anahtar", "").trim();
        String other = String.valueOf(y.getString("yedek")).trim().toLowerCase(Locale.ENGLISH).replace('_', '-');
        Spare s = other.equals("ip-api") ? Spare.IP_API : other.equals("iphub") ? Spare.IPHUB : Spare.YOK;
        spareKey = y.getString("yedek-anahtar", "").trim();
        if (s == Spare.IPHUB && spareKey.isEmpty()) {
            log.warning("vpn.yml: yedek: iphub için yedek-anahtar gerekir, yedek kapalı.");
            s = Spare.YOK;
        } else if (s == Spare.YOK && !other.equals("yok") && !other.equals("null") && !other.isEmpty()) {
            log.warning("vpn.yml: yedek anlaşılamadı: \"" + other + "\" (yok, ip-api, iphub)");
        }
        spare = s;
        proxy = BanRules.pick(y, "vekil", Act.ENGELLE, "vpn.yml", log);
        hosting = BanRules.pick(y, "veri-merkezi", Act.UYAR, "vpn.yml", log);
        veteran = time(y, "eski-oyuncu", 7 * DAY, log);
        wait = Math.max(1, Math.min(8, y.getInt("bekleme", 3)));
        long k = time(y, "onbellek", 7 * DAY, log);
        keep = Math.max(3_600_000L, k);
        contact = y.getString("iletisim", "").trim();
        for (String a : y.getStringList("izinli-adresler")) {
            Range r = range(a.trim());
            if (r != null) {
                ranges.add(r);
            } else if (!a.trim().isEmpty()) {
                log.warning("vpn.yml: izinli-adresler içindeki \"" + a + "\" anlaşılamadı (örnek: 85.10.20.30 ya da 85.10.20.0/24)");
            }
        }
        for (String p : y.getStringList("izinli-saglayicilar")) {
            if (!p.trim().isEmpty()) {
                providers.add(p.trim().toLowerCase(Locale.ENGLISH));
            }
        }
    }

    private static long time(YamlConfiguration y, String key, long fallback, Logger log) {
        String s = String.valueOf(y.getString(key)).trim();
        long t = Punishments.length(s);
        if (t < 0) {
            log.warning("vpn.yml: " + key + " anlaşılamadı: \"" + s + "\" (örnek: 7d, 12h, 0). Şimdilik " + Punishments.format(fallback) + ".");
            return fallback;
        }
        return t;
    }

    /** Yalniz rakamla yazilmis adres: alan adi sorgusu yapilmaz. */
    private static byte[] bytes(String ip) {
        if (!ip.matches("\\d{1,3}(?:\\.\\d{1,3}){3}") && !ip.matches("[0-9a-fA-F:.]*:[0-9a-fA-F:.]*:[0-9a-fA-F:.]*")) {
            return null;
        }
        try {
            return InetAddress.getByName(ip).getAddress();
        } catch (UnknownHostException e) {
            return null;
        }
    }

    private static Range range(String s) {
        String[] p = s.split("/", 2);
        Range r = new Range();
        r.address = bytes(p[0].trim());
        if (r.address == null) {
            return null;
        }
        r.bits = r.address.length * 8;
        if (p.length == 2) {
            if (!p[1].trim().matches("\\d{1,3}") || Integer.parseInt(p[1].trim()) > r.bits) {
                return null;
            }
            r.bits = Integer.parseInt(p[1].trim());
        }
        return r;
    }

    /** Adres hep izinliler listesinde mi. */
    public boolean passes(String ip) {
        byte[] a = ranges.isEmpty() ? null : bytes(ip);
        if (a == null) {
            return false;
        }
        for (Range r : ranges) {
            boolean same = r.address.length == a.length;
            for (int i = 0; same && i < r.bits; i++) {
                int mask = 0x80 >> (i & 7);
                same = (r.address[i >> 3] & mask) == (a[i >> 3] & mask);
            }
            if (same) {
                return true;
            }
        }
        return false;
    }

    /** Saglayici hep izinliler listesinde mi. */
    public boolean trusts(String provider) {
        String p = provider.toLowerCase(Locale.ENGLISH);
        return providers.stream().anyMatch(p::contains);
    }

    public static VpnRules load(JavaPlugin plugin) throws IOException, InvalidConfigurationException {
        return new VpnRules(ConfigFile.load(plugin, "vpn.yml"), plugin.getLogger());
    }
}
