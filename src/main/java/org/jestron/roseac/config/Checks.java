package org.jestron.roseac.config;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jestron.roseac.check.Category;
import org.jestron.roseac.check.CheckConfig;
import org.jestron.roseac.check.CheckType;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** kontroller.yml: her kontrolun durumu, seviyesi ve cezasi. */
public final class Checks {

    private final File file;
    private final CheckConfig[] configs = new CheckConfig[CheckType.values().length];

    private Checks(File file) {
        this.file = file;
    }

    public static Checks load(File folder) throws IOException, InvalidConfigurationException {
        Checks c = new Checks(new File(folder, "kontroller.yml"));
        List<String> lines;
        if (c.file.exists()) {
            lines = Files.readAllLines(c.file.toPath(), StandardCharsets.UTF_8);
        } else {
            Files.createDirectories(folder.toPath());
            lines = new ArrayList<>(header());
        }
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(String.join("\n", lines));
        boolean changed = false;
        Category last = null;
        for (CheckType t : CheckType.values()) {
            if (!y.isConfigurationSection(t.key())) {
                if (t.category != last) {
                    lines.add("");
                    lines.add("# ===== " + t.category.title + " =====");
                    last = t.category;
                }
                lines.addAll(section(t));
                changed = true;
            }
        }
        if (changed) {
            Files.write(c.file.toPath(), lines, StandardCharsets.UTF_8);
            y.loadFromString(String.join("\n", lines));
        }
        for (CheckType t : CheckType.values()) {
            CheckConfig k = new CheckConfig();
            String p = t.key() + ".";
            k.enabled = y.getBoolean(p + "aktif", true);
            k.block = y.getBoolean(p + "engelle", t.block);
            k.level = CheckConfig.levelOf(y.getString(p + "seviye", "orta"));
            k.punishment = y.getString(p + "ceza", t.punishment).toLowerCase(Locale.ROOT);
            k.punishAt = Math.max(1, y.getDouble(p + "ceza-vl", t.punishAt));
            k.alertAt = y.getDouble(p + "bildirim-vl", t.alertAt);
            k.decay = Math.max(0, y.getDouble(p + "dakikada-azalma", t.decay));
            c.configs[t.ordinal()] = k;
        }
        return c;
    }

    private static List<String> header() {
        return Arrays.asList(
                "# RoseAC kontrolleri. Değişiklikten sonra: /roseac yenile  (menüden değiştirmek için: /roseac menu)",
                "#",
                "# aktif:            kontrol çalışsın mı",
                "# engelle:          hile anında engellensin mi (geri çekme, vuruş veya blok iptali)",
                "# seviye:           dusuk, orta, yuksek. Yükseldikçe daha çabuk yakalar, düşük en toleranslı olanıdır",
                "# ceza:             yok, ya da cezalar.yml içindeki bir ad (kick, gecici-ban, ban ...)",
                "# ceza-vl:          bu ihlal seviyesine (VL) ulaşınca ceza uygulanır",
                "# bildirim-vl:      yetkililere bu seviyeden sonra bildirilir",
                "# dakikada-azalma:  VL her dakika bu kadar düşer");
    }

    private static List<String> section(CheckType t) {
        return Arrays.asList(
                "",
                "# " + t.description,
                t.key() + ":",
                "  aktif: true",
                "  engelle: " + t.block,
                "  seviye: orta",
                "  ceza: " + t.punishment,
                "  ceza-vl: " + number(t.punishAt),
                "  bildirim-vl: " + number(t.alertAt),
                "  dakikada-azalma: " + number(t.decay));
    }

    public static String number(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v);
    }

    public CheckConfig get(CheckType t) {
        return configs[t.ordinal()];
    }

    /** Tek bir ayari dosyada degistirir (yorumlar korunur). Bellekteki deger cagiran tarafindan guncellenir. */
    public synchronized void save(CheckType t, String key, String value) throws IOException {
        List<String> lines = Files.readAllLines(file.toPath(), StandardCharsets.UTF_8);
        Files.write(file.toPath(), YamlEditor.set(lines, t.key(), key, value), StandardCharsets.UTF_8);
    }
}
