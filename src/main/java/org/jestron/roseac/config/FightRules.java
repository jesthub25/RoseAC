package org.jestron.roseac.config;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeMap;
import java.util.logging.Logger;

/** savas.yml */
public final class FightRules {

    public enum Show { EKRAN, CUBUK, YOK }

    public final boolean active;
    /** Milisaniye. */
    public final long span;
    public final Set<String> worlds = new HashSet<>();
    public final boolean clans;
    public final boolean arenas;
    public final boolean harmless;
    public final boolean endOnKill;
    public final Show show;
    public final boolean kill;
    public final boolean killKicked;
    public final boolean announce;
    public final boolean discord;
    public final List<String> commands;
    public final long memory;
    /** Kacinci kacista -> komutlar. */
    public final TreeMap<Integer, List<String>> repeats = new TreeMap<>();
    /** Listedekiler yasak mi; degilse yalniz listedekiler serbest. */
    public final boolean blacklist;
    private final Set<String> words = new HashSet<>();
    private final List<String> phrases = new ArrayList<>();
    public final boolean groundFlight;
    public final boolean elytra;
    public final boolean pearl;
    public final boolean chorus;
    public final boolean portal;
    public final boolean teleport;
    public final boolean safeZone;
    /** Olunce esyalarin dagilacagi yaricap (blok); -1 = oyunun kendi dagitmasi. */
    public final double scatter;
    public final boolean saveVoid;

    FightRules(YamlConfiguration y, Logger log) {
        active = y.getBoolean("aktif");
        int seconds = y.getInt("sure");
        if (seconds < 1 || seconds > 600) {
            log.warning("savas.yml: sure 1 ile 600 saniye arasında olmalı: " + y.get("sure"));
            seconds = 15;
        }
        span = seconds * 1000L;
        y.getStringList("kapali-dunyalar").forEach(w -> worlds.add(w.toLowerCase(Locale.ROOT)));
        clans = y.getBoolean("klan");
        arenas = y.getBoolean("arena");
        harmless = y.getBoolean("hasarsiz-vurus");
        endOnKill = y.getBoolean("oldurunce-bitir");
        show = pick(y, "gosterge", log, Show.EKRAN, "ekran", Show.EKRAN, "cubuk", Show.CUBUK, "yok", Show.YOK);
        kill = y.getBoolean("cikinca-oldur");
        killKicked = y.getBoolean("atilinca-oldur");
        announce = y.getBoolean("duyur");
        discord = y.getBoolean("discord");
        commands = y.getStringList("komutlar");
        long ms = Punishments.duration(String.valueOf(y.get("tekrar-suresi")));
        if (ms <= 0) {
            log.warning("savas.yml: tekrar-suresi anlaşılamadı: \"" + y.get("tekrar-suresi") + "\" (örnek: 7d)");
            ms = 7 * 86_400_000L;
        }
        memory = ms;
        ConfigurationSection again = y.getConfigurationSection("tekrar");
        if (again != null) {
            for (String k : again.getKeys(false)) {
                List<String> lines = again.isList(k) ? again.getStringList(k) : new ArrayList<>();
                if (!again.isList(k) && again.getString(k) != null) {
                    lines.add(again.getString(k));
                }
                if (k.matches("[1-9]\\d{0,3}")) {
                    repeats.put(Integer.parseInt(k), lines);
                } else {
                    log.warning("savas.yml: tekrar altında sayı olmalı: \"" + k + "\"");
                }
            }
        }
        blacklist = pick(y, "komut-modu", log, Boolean.TRUE, "yasak", Boolean.TRUE, "izin", Boolean.FALSE);
        for (String s : y.getStringList(blacklist ? "yasak-komutlar" : "izinli-komutlar")) {
            String c = s.trim().toLowerCase(Locale.ROOT).replaceFirst("^/+", "").replaceAll("\\s+", " ");
            if (c.indexOf(' ') > 0) {
                phrases.add(c);
            } else if (!c.isEmpty()) {
                words.add(c);
            }
        }
        groundFlight = y.getBoolean("ucus-kapat");
        elytra = y.getBoolean("elytra");
        pearl = y.getBoolean("inci");
        chorus = y.getBoolean("nakarat");
        portal = y.getBoolean("gecit");
        teleport = y.getBoolean("eklenti-isinlama");
        safeZone = y.getBoolean("guvenli-bolge");
        String far = String.valueOf(y.get("esya-yaricapi")).trim().replace(',', '.').toLowerCase(Locale.ENGLISH).replace('ı', 'i');
        double wide = -1;
        if (far.matches("\\d+(\\.\\d+)?")) {
            wide = Double.parseDouble(far);
            if (wide > 10) {
                log.warning("savas.yml: esya-yaricapi en çok 10 olabilir: " + far);
                wide = 10;
            }
        } else if (!far.equals("kapali") && !far.equals("false")) {
            log.warning("savas.yml: esya-yaricapi anlaşılamadı: \"" + far + "\" (örnek: 2, 0.5 ya da kapali)");
            wide = 2;
        }
        scatter = wide;
        saveVoid = y.getBoolean("bosluktan-kurtar");
    }

    @SuppressWarnings("unchecked")
    private static <T> T pick(YamlConfiguration y, String key, Logger log, T fallback, Object... all) {
        // Tirnaksiz yazilan "yok" gibi degerler YAML'de baska ture donebilir
        String s = String.valueOf(y.get(key)).trim().toLowerCase(Locale.ENGLISH).replace('ı', 'i').replace('ç', 'c').replace('ğ', 'g').replace('ö', 'o');
        StringBuilder names = new StringBuilder();
        for (int i = 0; i < all.length; i += 2) {
            if (all[i].equals(s)) {
                return (T) all[i + 1];
            }
            names.append(names.length() == 0 ? "" : ", ").append(all[i]);
        }
        log.warning("savas.yml: " + key + " anlaşılamadı: \"" + y.get(key) + "\" (seçenekler: " + names + ")");
        return fallback;
    }

    /**
     * Savasta kullanilabilir mi.
     *
     * @param names komutun yazilan adi, asil adi ve takma adlari
     * @param rest  adindan sonra yazilanlar
     */
    public boolean allows(Collection<String> names, String rest) {
        String tail = rest.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        boolean listed = false;
        for (String n : names) {
            String name = n.toLowerCase(Locale.ROOT);
            listed |= words.contains(name);
            for (String p : phrases) {
                listed |= (name + " " + tail + " ").startsWith(p + " ");
            }
        }
        return listed != blacklist;
    }

    public static FightRules load(JavaPlugin plugin) throws IOException, InvalidConfigurationException {
        YamlConfiguration y = ConfigFile.load(plugin, "savas.yml");
        return new FightRules(y, plugin.getLogger());
    }
}
