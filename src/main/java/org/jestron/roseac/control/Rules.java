package org.jestron.roseac.control;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import org.jestron.roseac.config.ConfigFile;
import org.jestron.roseac.config.Punishments;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.logging.Logger;

/** kontrol.yml */
public final class Rules {

    /** Kendiliginden verilen yasak; sure ms, 0 = suresiz. */
    static final class Ban {
        final long time;
        final String reason;

        Ban(long time, String reason) {
            this.time = time;
            this.reason = reason;
        }
    }

    /** Saniye. */
    final int call;
    final int code;
    final Ban absent;
    final Ban confessed;
    /** Daha once de itiraf etmis olana. */
    final Ban confessedAgain;
    final boolean confessAuto;
    final Ban escaped;
    final int escapeWait;
    /** Yetkilinin sectigi yasaklar. */
    public final List<Long> bans;
    final String cheat;
    final int staffWait;
    /** Discord'daki yetkili bu kadar hicbir sey yapmazsa kontrol biter (sn). */
    final int remoteWait;
    final double radius;
    final boolean hubFirst;
    final Set<String> commands;
    final String publicMark;
    /** Konusma kayitlarinin omru (ms); 0 = yazilmaz. */
    final long keep;
    /** Kontrolde yasaklanan butun sunucuya duyurulsun. */
    final boolean announce;
    /** Bu kadar raporu olan oyuncu girince yetkililere haber verilir; 0 = kapali. */
    public final int notifyReports;

    Rules(YamlConfiguration y, Logger log) {
        call = Math.max(5, seconds(y, "cagri-suresi", 60, log));
        code = Math.max(10, seconds(y, "kod-suresi", 120, log));
        absent = ban(y, "gelmeme", 30, "Hile kontrolüne gelmeme", log);
        confessed = ban(y, "itiraf", 7, "Hile itirafı", log);
        confessedAgain = new Ban(length(y, "itiraf.tekrar-yasak", 30, log), confessed.reason);
        confessAuto = y.getBoolean("itiraf.otomatik");
        escaped = ban(y, "kacma", 30, "Hile kontrolünden kaçma", log);
        escapeWait = seconds(y, "kacma.bekleme", 180, log);
        List<Long> list = new ArrayList<>();
        for (String s : y.getStringList("hile.yasaklar")) {
            long t = Punishments.length(s);
            if (t < 0) {
                log.warning("kontrol.yml: hile.yasaklar içinde anlaşılmayan süre: \"" + s + "\" (örnek: 7d, 12h, 0)");
            } else if (list.size() < 7 && !list.contains(t)) {
                list.add(t);
            }
        }
        bans = list.isEmpty() ? Arrays.asList(30 * 86_400_000L, 0L) : list;
        cheat = y.getString("hile.sebep", "Hile");
        staffWait = seconds(y, "yetkili-bekleme", 300, log);
        remoteWait = Math.max(60, seconds(y, "discord-bekleme", 1800, log));
        radius = Math.max(2, y.getDouble("yaricap", 8));
        hubFirst = "hub".equalsIgnoreCase(y.getString("hubthat"));
        commands = new HashSet<>();
        for (String s : y.getStringList("izinli-komutlar")) {
            commands.add(s.trim().replaceFirst("^/", "").toLowerCase(Locale.ROOT));
        }
        announce = y.getBoolean("duyuru");
        notifyReports = Math.max(0, y.getInt("raporlu-giris"));
        publicMark = y.getString("genel-sohbet", "!").trim();
        String k = y.getString("kayit", "30d");
        long life = k.equals("kapali") || k.equals("false") ? 0 : Punishments.length(k);
        keep = life < 0 ? 30 * 86_400_000L : life;
    }

    public static Rules load(JavaPlugin plugin) throws IOException, InvalidConfigurationException {
        return new Rules(ConfigFile.load(plugin, "kontrol.yml"), plugin.getLogger());
    }

    private static int seconds(YamlConfiguration y, String key, int fallback, Logger log) {
        String s = String.valueOf(y.getString(key)).trim();
        long ms = s.matches("\\d{1,5}") ? Integer.parseInt(s) * 1000L : Punishments.duration(s);
        if (ms <= 0) {
            log.warning("kontrol.yml: " + key + " anlaşılamadı: \"" + s + "\". Örnek: 60s, 2m. Şimdilik " + fallback + " saniye kullanılıyor.");
            return fallback;
        }
        return (int) Math.min(86_400, ms / 1000);
    }

    private static Ban ban(YamlConfiguration y, String key, int days, String reason, Logger log) {
        return new Ban(length(y, key + ".yasak", days, log), y.getString(key + ".sebep", reason));
    }

    /** Anlasilmayan sure sonsuz yasaga donusmesin. */
    private static long length(YamlConfiguration y, String key, int days, Logger log) {
        String s = y.getString(key, days + "d");
        long t = Punishments.length(s);
        if (t >= 0) {
            return t;
        }
        log.warning("kontrol.yml: " + key + " anlaşılamadı: \"" + s + "\". Örnek: 7d, 12h ya da 0 (süresiz). Şimdilik " + days + " gün kullanılıyor.");
        return days * 86_400_000L;
    }
}
