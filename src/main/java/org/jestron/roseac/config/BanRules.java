package org.jestron.roseac.config;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.logging.Logger;

/** yasak.yml */
public final class BanRules {

    /** Yasakli oyuncuyla ayni adresten giren baska hesap. */
    public enum Neighbours { KAPALI, UYAR, ENGELLE }

    /** Komutlari sahiplenme: oto, evet, hayir. */
    public enum Take { OTO, EVET, HAYIR }

    public final Take commands;
    /** Sure yazilmadan verilen yasak (ms); 0 = suresiz. */
    public final long fallback;
    public final boolean needReason;
    public final boolean announce;
    public final Neighbours neighbours;
    public final boolean tellTries;

    BanRules(YamlConfiguration y, Logger log) {
        commands = take(y, "yasak.yml", log);
        String s = y.getString("varsayilan-sure", "0");
        long t = Punishments.length(s);
        if (t < 0) {
            log.warning("yasak.yml: varsayilan-sure anlaşılamadı: \"" + s + "\" (örnek: 7d, 12h, 0). Şimdilik süresiz.");
            t = 0;
        }
        fallback = t;
        needReason = y.getBoolean("sebep-zorunlu");
        announce = y.getBoolean("duyuru");
        neighbours = pick(y, "yan-hesap", Neighbours.UYAR, "yasak.yml", log);
        tellTries = y.getBoolean("giris-denemesi");
    }

    public static Take take(YamlConfiguration y, String file, Logger log) {
        String s = String.valueOf(y.getString("komutlar"));
        // YAML evet/hayir yerine true/false yazani da anlar
        return s.equals("true") ? Take.EVET : s.equals("false") ? Take.HAYIR : pick(y, "komutlar", Take.OTO, file, log);
    }

    private static <E extends Enum<E>> E pick(YamlConfiguration y, String key, E fallback, String file, Logger log) {
        String s = String.valueOf(y.getString(key)).trim().toLowerCase(Locale.ENGLISH).replace('ı', 'i');
        List<E> all = Arrays.asList(fallback.getDeclaringClass().getEnumConstants());
        for (E e : all) {
            if (e.name().toLowerCase(Locale.ENGLISH).equals(s)) {
                return e;
            }
        }
        log.warning(file + ": " + key + " anlaşılamadı: \"" + s + "\". Şimdilik " + fallback.name().toLowerCase(Locale.ENGLISH) + " kullanılıyor.");
        return fallback;
    }

    public static BanRules load(JavaPlugin plugin) throws IOException, InvalidConfigurationException {
        return new BanRules(ConfigFile.load(plugin, "yasak.yml"), plugin.getLogger());
    }
}
