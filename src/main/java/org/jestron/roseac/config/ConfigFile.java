package org.jestron.roseac.config;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.zip.CRC32;

/** UTF-8 ayar dosyalari: yoksa jar icinden cikarilir, eksik anahtarlar jar icindekinden tamamlanir. */
public final class ConfigFile {

    /** Onceki surumlerle gelen dosyalarin ozetleri (CRC32). */
    private static final Map<String, List<Long>> SHIPPED = new HashMap<>();

    static {
        SHIPPED.put("discord-gorunum.yml", Collections.singletonList(255841701L));
        SHIPPED.put("destek.yml", Collections.singletonList(2580124781L));
        SHIPPED.put("config.yml", Arrays.asList(3924764169L, 4001322284L, 2212436067L, 3721986526L, 0x5f8dfc5bL, 172854444L, 1807035785L, 3476672332L, 3435412310L, 3232826016L, 3451028777L));
        SHIPPED.put("messages.yml", Arrays.asList(1350701959L, 2892821311L, 3952830542L, 3783340648L, 0x810e4309L, 2237266711L, 2261769073L, 2703787595L, 2175279963L, 3561016796L, 434912952L, 3191993821L, 4245176405L, 2417745793L, 4149509015L, 1917516775L, 1875935732L));
        SHIPPED.put("cezalar.yml", Arrays.asList(1066168258L, 2942075626L, 1298473694L, 3529251211L));
        SHIPPED.put("yardim.yml", Arrays.asList(3173601689L, 1610671581L, 866514177L, 0x101987L, 3345685813L, 860247322L, 819517429L, 3968159229L, 597502360L, 3870976862L, 2209849149L, 3886850715L, 3881582500L, 3271083629L, 4001519700L, 2423325171L, 2196632030L));
        SHIPPED.put("vanish.yml", Arrays.asList(1612909299L, 820295128L, 3752824557L));
        SHIPPED.put("sohbet.yml", Arrays.asList(3775415084L));
        SHIPPED.put("ceza-menusu.yml", Arrays.asList(3677119214L));
        SHIPPED.put("kontrol.yml", Arrays.asList(1745852193L, 3951557440L, 3875477239L));
    }

    private static long crc(File f) throws IOException {
        CRC32 c = new CRC32();
        c.update(Files.readAllBytes(f.toPath()));
        return c.getValue();
    }

    private ConfigFile() {
    }

    /** Sahibinin degistirdigi eski messages.yml: yalnizca dokunulmamis RoseAC yazilari gullu logoya cevrilir. */
    private static void upgrade(File f) throws IOException {
        String s = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        String n = reports(rose(s)).replaceAll("(?m)^\\h*- \"[^\"\\r\\n]*/kontrolalani oda[^\"\\r\\n]*\"\\h*\\r?\\n", "");
        if (!n.equals(s)) {
            Files.write(f.toPath(), n.getBytes(StandardCharsets.UTF_8));
        }
    }

    /** 1.5.0: raporlar numarayla degil oyuncu adiyla anilir; {no} iceren eski metinler yenilenir. */
    static String reports(String s) {
        String[][] old = {
                {"yetkili: \"{onek}&#ffd166Rapor #{no}: &f{oyuncu} &8- &7{sebep} &8({raporlayan})\"",
                        "yetkili: \"{onek}&#ffd166Rapor: &f{oyuncu} &8- &7{sebep} &8({raporlayan}) &8\u2022 &#ffd166{adet} rapor\""},
                {"satir: \"&#ffd166#{no} &f{oyuncu} &8- &7{sebep} &8({raporlayan}){inceleyen}\"",
                        "satir: \"&f{oyuncu} &#ffd166{adet} rapor &8({kisi} kişi) &8- &7son: {sebep}{inceleyen}\""},
                {"ustlenildi: \"{onek}&aRapor #{no} sende.\"", "ustlenildi: \"{onek}&a{oyuncu} raporları sende.\""},
                {"kapatildi: \"{onek}&aRapor #{no} kapatıldı.\"", "kapatildi: \"{onek}&a{oyuncu} için {adet} rapor kapatıldı ve silindi.\""},
        };
        if (!s.contains("{no}") || s.contains("\nrapormenu:")) {
            return s;
        }
        for (String[] r : old) {
            s = s.replace(r[0], r[1]);
        }
        // Sahibinin degistirdigi satirlarda yalniz anlamsiz kalan numara silinir
        return s.replace("#{no} ", "").replace(" #{no}", "");
    }

    /** 1.7.1: sahibinin degistirdigi vanish.yml'e yeni ayarlar aciklamasiyla eklenir. */
    static String hands(String s) {
        if (Pattern.compile("(?m)^blok:").matcher(s).find()) {
            return s;
        }
        return s + (s.endsWith("\n") ? "" : "\n") + "\n# Gizliyken blok koyma, kırma ve dünyayı değiştiren her şey (kova, çakmak, tablo, tekne...)\nblok: false\n"
                + "# Kapı, düğme, binek, köylü kullanma. Kapı, düğme ve kol eğilerek, el boşken yine çalışır\netkilesim: false\n"
                + "# Ok, kartopu, inci, iksir, olta atma\nfirlat: false\n# Hayvan ve canavarlara vurma\ncanliya-vur: false\n";
    }

    static String rose(String s) {
        if (Pattern.compile("(?m)^logo:").matcher(s).find()) {
            return s;
        }
        String old = "&#ff5c8a&lRoseAC";
        return s.replace("onek: \"" + old + " &8»&7 \"", "gul: \"&#ff2e63\u2740\"\n"
                        + "logo: \"{gul} &#ff2e63&lR&#ff4773&lo&#ff6083&ls&#ff7993&le&#ff92a3&lA&#ffabb3&lC\"\n"
                        + "baslik: \"&#d81b52\u2740 &#8f1239&lRoseAC\"\nonek: \"{logo} &8»&7 \"")
                .replace("- \"" + old + "\"", "- \"{logo}\"")
                .replace("\"" + old + " &7{surum}", "\"{logo} &7{surum}")
                .replace("\"" + old + " &8»&7 {konu}", "\"{onek}{konu}")
                .replace("ana: \"RoseAC\"", "ana: \"{baslik}\"")
                .replace(": \"RoseAC - ", ": \"{baslik} &8\u2022 &0");
    }

    public static YamlConfiguration load(JavaPlugin plugin, String name) throws IOException, InvalidConfigurationException {
        return load(plugin, name, '.');
    }

    /** @param separator anahtarlarin icinde nokta olabilen dosyada baska bir ayrac */
    public static YamlConfiguration load(JavaPlugin plugin, String name, char separator) throws IOException, InvalidConfigurationException {
        File f = new File(plugin.getDataFolder(), name);
        if (f.exists() && SHIPPED.getOrDefault(name, Collections.emptyList()).contains(crc(f))) {
            // Sahibi hic degistirmemis: yeni surumun ayar ve metinleri gelsin
            Files.delete(f.toPath());
        }
        if (!f.exists()) {
            Files.createDirectories(f.getParentFile().toPath());
            try (InputStream in = plugin.getResource(name)) {
                if (in == null) {
                    throw new IOException(name + " jar icinde yok");
                }
                Files.copy(in, f.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        }
        if (name.equals("messages.yml")) {
            upgrade(f);
        }
        if (name.equals("vanish.yml")) {
            String s = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8), next = hands(s);
            if (!next.equals(s)) {
                Files.write(f.toPath(), next.getBytes(StandardCharsets.UTF_8));
            }
        }
        YamlConfiguration y = new YamlConfiguration();
        y.options().pathSeparator(separator);
        try {
            y.loadFromString(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
        } catch (InvalidConfigurationException e) {
            throw new InvalidConfigurationException(name + ": " + e.getMessage(), e);
        }
        try (InputStream in = plugin.getResource(name)) {
            if (in != null) {
                y.setDefaults(YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8)));
            }
        }
        return y;
    }
}
