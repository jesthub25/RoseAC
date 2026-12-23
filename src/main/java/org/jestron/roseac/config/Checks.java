package org.jestron.roseac.config;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jestron.roseac.check.Category;
import org.jestron.roseac.check.CheckConfig;
import org.jestron.roseac.check.CheckType;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/** Bir koruma duzeyi: duzeyler/basit.yml, orta.yml, zor.yml ya da sunucu sahibinin ekledigi baska bir dosya. */
public final class Checks {

    public static final String FOLDER = "duzeyler";
    /** Komutla degistirilebilen ayarlar. */
    public static final List<String> KEYS = Arrays.asList("aktif", "engelle", "seviye", "ceza", "ceza-vl", "bildirim-vl");
    public static final List<String> BUILTIN = Arrays.asList("basit", "orta", "zor");
    private static final String FALLBACK = "orta";

    public final String level;
    public final String about;
    /** Bir saniyede izin verilen en fazla vurus ve blok koyma. */
    public final int maxCps;
    public final int maxPlaces;
    public final long alertInterval;
    /** Uc ve daha cok savas kontrolu birlikte isaretlenirse tek tek sinira varmalari beklenmez. */
    public final boolean together;
    private final File file;
    private final CheckConfig[] configs = new CheckConfig[CheckType.ALL.length];

    private Checks(String level, File file, YamlConfiguration y) {
        this.level = level;
        this.file = file;
        about = y.getString("genel.aciklama", "");
        maxCps = Math.max(5, y.getInt("genel.en-yuksek-cps", 22));
        maxPlaces = Math.max(5, y.getInt("genel.saniyede-blok", 22));
        alertInterval = Math.max(0, y.getLong("genel.bildirim-aralik-ms", 1500));
        together = y.getBoolean("genel.birlesik-savas", true);
        for (CheckType t : CheckType.ALL) {
            CheckConfig k = new CheckConfig();
            String p = t.key() + ".";
            k.enabled = y.getBoolean(p + "aktif", true);
            k.block = y.getBoolean(p + "engelle", t.block);
            k.level = CheckConfig.levelOf(y.getString(p + "seviye", "orta"));
            k.punishment = String.valueOf(y.getString(p + "ceza", t.punishment)).toLowerCase(Locale.ROOT);
            k.punishAt = Math.max(1, y.getDouble(p + "ceza-vl", t.punishAt));
            k.alertAt = y.getDouble(p + "bildirim-vl", t.alertAt);
            k.decay = Math.max(0, y.getDouble(p + "dakikada-azalma", t.decay));
            configs[t.ordinal()] = k;
        }
    }

    /** Dosya adinda kullanilabilecek duzey adi. */
    public static String name(String s) {
        String n = s.trim().toLowerCase(Locale.ROOT).replace('\u0131', 'i');
        return n.matches("[a-z0-9_-]{1,24}") ? n : "";
    }

    /** Hazir uc duzeyi (yoksa cikararak) ve klasordeki diger dosyalari okur. */
    public static Map<String, Checks> loadAll(File folder, Function<String, InputStream> jar) throws IOException, InvalidConfigurationException {
        File dir = new File(folder, FOLDER);
        Files.createDirectories(dir.toPath());
        List<String> names = new ArrayList<>(BUILTIN);
        String[] found = dir.list();
        if (found != null) {
            Arrays.sort(found);
            for (String f : found) {
                String n = f.endsWith(".yml") ? name(f.substring(0, f.length() - 4)) : "";
                if (!n.isEmpty() && f.equals(n + ".yml") && !names.contains(n)) {
                    names.add(n);
                }
            }
        }
        Map<String, Checks> out = new LinkedHashMap<>();
        for (String n : names) {
            out.put(n, load(folder, jar, n));
        }
        return out;
    }

    public static Checks load(File folder, Function<String, InputStream> jar, String level) throws IOException, InvalidConfigurationException {
        File file = new File(folder, FOLDER + "/" + level + ".yml");
        String source = FOLDER + "/" + (BUILTIN.contains(level) ? level : FALLBACK) + ".yml";
        if (!file.exists()) {
            Files.createDirectories(file.getParentFile().toPath());
            try (InputStream in = open(jar, source)) {
                Files.copy(in, file.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        }
        YamlConfiguration factory;
        try (InputStream in = open(jar, source)) {
            factory = YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
        List<String> lines = Files.readAllLines(file.toPath(), StandardCharsets.UTF_8);
        YamlConfiguration y = new YamlConfiguration();
        try {
            y.loadFromString(String.join("\n", lines));
        } catch (InvalidConfigurationException e) {
            throw new InvalidConfigurationException(FOLDER + "/" + file.getName() + ": " + e.getMessage(), e);
        }
        // Guncellemeyle gelen yeni kontroller dosyanin sonuna eklenir; var olan satirlara dokunulmaz.
        Category last = null;
        boolean changed = false;
        for (CheckType t : CheckType.ALL) {
            if (!y.isConfigurationSection(t.key())) {
                if (t.category != last) {
                    lines.add("");
                    lines.add("# ===== " + t.category.title + " =====");
                    last = t.category;
                }
                lines.addAll(section(t, factory));
                changed = true;
            }
        }
        if (changed) {
            Files.write(file.toPath(), lines, StandardCharsets.UTF_8);
            y.loadFromString(String.join("\n", lines));
        }
        y.setDefaults(factory);
        return new Checks(level, file, y);
    }

    private static InputStream open(Function<String, InputStream> jar, String name) throws IOException {
        InputStream in = jar.apply(name);
        if (in == null) {
            throw new IOException(name + " jar icinde yok");
        }
        return in;
    }

    /** Hazir duzeyi fabrika ayarina dondurur; eski hali .yedek olarak kalir. */
    public static void reset(File folder, Function<String, InputStream> jar, String level) throws IOException {
        File file = new File(folder, FOLDER + "/" + level + ".yml");
        if (file.exists()) {
            Files.copy(file.toPath(), new File(folder, FOLDER + "/" + level + ".yml.yedek").toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
        try (InputStream in = open(jar, FOLDER + "/" + level + ".yml")) {
            Files.copy(in, file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /**
     * 1.0.0'dan gecis: tek kontroller.yml, sahibi degistirdiyse duzeyler/ozel.yml olur, degistirmediyse yedege ayrilir.
     *
     * @return kullanilmasi gereken duzey; gecis yoksa ya da dosya degistirilmemisse null
     */
    public static String migrate(File folder, YamlConfiguration config) throws IOException, InvalidConfigurationException {
        File old = new File(folder, "kontroller.yml");
        if (!old.exists()) {
            return null;
        }
        List<String> lines = Files.readAllLines(old.toPath(), StandardCharsets.UTF_8);
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(String.join("\n", lines));
        boolean touched = false;
        for (CheckType t : CheckType.ALL) {
            String p = t.key() + ".";
            touched |= !y.getBoolean(p + "aktif", true) || y.getBoolean(p + "engelle", t.block) != t.block
                    || !y.getString(p + "seviye", "orta").equals("orta") || !y.getString(p + "ceza", t.punishment).equals(t.punishment)
                    || y.getDouble(p + "ceza-vl", t.punishAt) != t.punishAt || y.getDouble(p + "bildirim-vl", t.alertAt) != t.alertAt
                    || y.getDouble(p + "dakikada-azalma", t.decay) != t.decay;
        }
        int cps = config.getInt("en-yuksek-cps", 22), places = config.getInt("saniyede-blok", 22);
        touched |= cps != 22 || places != 22;
        if (!touched) {
            Files.move(old.toPath(), new File(folder, "kontroller.yml.yedek").toPath(), StandardCopyOption.REPLACE_EXISTING);
            return null;
        }
        List<String> out = new ArrayList<>(Arrays.asList("genel:", "  aciklama: \"Senin eski ayarların\"", "  en-yuksek-cps: " + cps,
                "  saniyede-blok: " + places, "  bildirim-aralik-ms: " + config.getLong("bildirim.aralik-ms", 1500), ""));
        out.addAll(lines);
        File target = new File(folder, FOLDER + "/ozel.yml");
        Files.createDirectories(target.getParentFile().toPath());
        Files.write(target.toPath(), out, StandardCharsets.UTF_8);
        Files.move(old.toPath(), new File(folder, "kontroller.yml.yedek").toPath(), StandardCopyOption.REPLACE_EXISTING);
        return "ozel";
    }

    private static List<String> section(CheckType t, YamlConfiguration f) {
        String p = t.key() + ".";
        return Arrays.asList(
                "",
                "# " + t.description,
                t.key() + ":",
                "  aktif: true",
                "  engelle: " + f.getBoolean(p + "engelle", t.block),
                "  seviye: " + f.getString(p + "seviye", "orta"),
                "  ceza: " + f.getString(p + "ceza", t.punishment),
                "  ceza-vl: " + number(f.getDouble(p + "ceza-vl", t.punishAt)),
                "  bildirim-vl: " + number(f.getDouble(p + "bildirim-vl", t.alertAt)),
                "  dakikada-azalma: " + number(f.getDouble(p + "dakikada-azalma", t.decay)));
    }

    public static String number(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v);
    }

    public CheckConfig get(CheckType t) {
        return configs[t.ordinal()];
    }

    public int active() {
        int n = 0;
        for (CheckConfig c : configs) {
            n += c.enabled ? 1 : 0;
        }
        return n;
    }

    /** Ceza veren acik kontrollerin sayisi. */
    public int punishing() {
        int n = 0;
        for (CheckConfig c : configs) {
            n += c.enabled && !c.punishment.equals("yok") ? 1 : 0;
        }
        return n;
    }

    /**
     * Oyundan ya da Discord'dan gelen ayar degisikligi: denetlenir, uygulanir ve dosyaya yazilir.
     *
     * @return yazilan deger; ayar ya da deger gecersizse null
     */
    public String change(CheckType t, String key, String raw, Punishments punishments) throws IOException {
        CheckConfig c = get(t);
        String v = raw.trim().toLowerCase(Locale.ROOT);
        try {
            switch (key) {
                case "aktif":
                case "engelle": {
                    boolean on = Arrays.asList("true", "ac", "aç", "açık", "acik", "evet", "on").contains(v);
                    if (!on && !Arrays.asList("false", "kapat", "kapalı", "kapali", "hayir", "hayır", "off").contains(v)) {
                        return null;
                    }
                    if (key.equals("aktif")) {
                        c.enabled = on;
                    } else {
                        c.block = on;
                    }
                    v = String.valueOf(on);
                    break;
                }
                case "seviye":
                    if (!Arrays.asList("dusuk", "düşük", "orta", "yuksek", "yüksek").contains(v)) {
                        return null;
                    }
                    c.level = CheckConfig.levelOf(v);
                    v = CheckConfig.levelName(c.level);
                    break;
                case "ceza":
                    if (!punishments.names().contains(v)) {
                        return null;
                    }
                    c.punishment = v;
                    break;
                case "ceza-vl":
                    c.punishAt = points(v, 1);
                    v = number(c.punishAt);
                    break;
                case "bildirim-vl":
                    c.alertAt = points(v, 0);
                    v = number(c.alertAt);
                    break;
                default:
                    return null;
            }
        } catch (NumberFormatException e) {
            return null;
        }
        save(t, key, v);
        return v;
    }

    /** "nan" ya da "infinity" yazilirsa ceza hic gelmezdi. */
    private static double points(String v, double least) {
        double d = Double.parseDouble(v.replace(',', '.'));
        if (Double.isNaN(d) || d < least || d > 1000) {
            throw new NumberFormatException(v);
        }
        return d;
    }

    /** Tek bir ayari dosyada degistirir (yorumlar korunur). Bellekteki deger cagiran tarafindan guncellenir. */
    public synchronized void save(CheckType t, String key, String value) throws IOException {
        List<String> lines = Files.readAllLines(file.toPath(), StandardCharsets.UTF_8);
        Files.write(file.toPath(), YamlEditor.set(lines, t.key(), key, value), StandardCharsets.UTF_8);
    }
}
