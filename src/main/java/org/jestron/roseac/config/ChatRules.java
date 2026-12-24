package org.jestron.roseac.config;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import org.jestron.roseac.chat.ChatFilter;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;

/** sohbet.yml */
public final class ChatRules {

    public final BanRules.Take commands;
    /** Sure yazilmadan atilan mute (ms); 0 = suresiz. */
    public final long fallback;
    public final boolean needReason;
    public final boolean announce;
    public final boolean mutedWriting;
    public final Set<String> mutedCommands;

    public final boolean swears;
    public final boolean hidden;
    public final boolean swearWriting;
    public final boolean swearWhispers;
    public final boolean autoAnnounce;
    public final double factor;
    public final long memory;
    public final long longest;

    public final boolean ads;
    public final long adMute;
    public final boolean adWhispers;

    public final boolean spam;
    public final int spamSame;
    public final int spamFast;
    public final int spamStrikes;
    public final long spamMute;

    /** Buyuk harf yuzdesi; kapaliysa 0. */
    public final int caps;
    public final int capsMin;

    /** Yapay zeka anahtari; kapaliysa bos. Hicbir yerde yazdirilmaz. */
    public final String key;
    public final boolean judge;
    /** Kapaliyken de: dosyada anahtar yazili mi. */
    public final boolean hasKey;
    public final String model;
    public final int timeout;

    public final ChatFilter filter;

    ChatRules(YamlConfiguration y, Logger log) {
        commands = BanRules.take(y, "sohbet.yml", log);
        fallback = time(y, "mute.varsayilan-sure", 3_600_000L, log);
        needReason = y.getBoolean("mute.sebep-zorunlu");
        announce = y.getBoolean("mute.duyuru");
        mutedWriting = y.getBoolean("mute.tabela-kitap");
        mutedCommands = new HashSet<>();
        for (String s : y.getStringList("mute.komutlar")) {
            mutedCommands.add(s.trim().replaceFirst("^/", "").toLowerCase(Locale.ROOT));
        }
        swears = y.getBoolean("kufur.aktif");
        hidden = y.getBoolean("kufur.gizlenmis");
        swearWriting = y.getBoolean("kufur.tabela-kitap");
        swearWhispers = y.getBoolean("kufur.ozel-mesaj");
        autoAnnounce = y.getBoolean("kufur.duyuru");
        factor = Math.max(1, Math.min(10, y.getDouble("kufur.tekrar-kat")));
        memory = time(y, "kufur.hatirlama", 30 * 86_400_000L, log);
        longest = time(y, "kufur.en-uzun", 7 * 86_400_000L, log);
        ads = y.getBoolean("reklam.aktif");
        adMute = time(y, "reklam.mute", 0, log);
        adWhispers = y.getBoolean("reklam.ozel-mesaj");
        spam = y.getBoolean("spam.aktif");
        spamSame = Math.max(0, y.getInt("spam.ayni-mesaj"));
        spamFast = Math.max(0, y.getInt("spam.bes-saniyede"));
        spamStrikes = Math.max(0, y.getInt("spam.mute-esik"));
        spamMute = time(y, "spam.mute", 300_000L, log);
        caps = y.getBoolean("buyuk-harf.aktif") ? Math.max(0, Math.min(100, y.getInt("buyuk-harf.oran"))) : 0;
        capsMin = Math.max(1, y.getInt("buyuk-harf.en-az-harf"));
        key = y.getBoolean("yapay-zeka.aktif") ? String.valueOf(y.getString("yapay-zeka.anahtar", "")).trim() : "";
        judge = !key.isEmpty();
        hasKey = !String.valueOf(y.getString("yapay-zeka.anahtar", "")).trim().isEmpty();
        model = String.valueOf(y.getString("yapay-zeka.model")).trim();
        timeout = Math.max(1, Math.min(30, y.getInt("yapay-zeka.sure-asimi")));
        if (y.getBoolean("yapay-zeka.aktif") && !judge) {
            log.warning("sohbet.yml: yapay-zeka.aktif açık ama anahtar boş, yalnızca kelime listesi kullanılacak.");
        }
        List<ChatFilter.Word> words = new ArrayList<>();
        for (Map<?, ?> m : y.getMapList("kufur.kelimeler")) {
            String w = text(m.get("kelime"));
            if (ChatFilter.normalize(w).replace("*", "").trim().isEmpty()) {
                continue;
            }
            String t = text(m.get("sure")), why = text(m.get("sebep"));
            long ms = Punishments.length(t);
            if (ms < 0) {
                log.warning("sohbet.yml: \"" + w + "\" için süre anlaşılamadı: \"" + t + "\" (örnek: 12h, 1d). Şimdilik 1 saat.");
                ms = 3_600_000L;
            }
            words.add(new ChatFilter.Word(w, ms, why.isEmpty() ? "Küfür" : why));
        }
        filter = new ChatFilter(words, y.getStringList("kufur.izinli"), y.getStringList("reklam.izinli"), hidden);
    }

    private static String text(Object o) {
        return o == null ? "" : String.valueOf(o).trim();
    }

    private static long time(YamlConfiguration y, String key, long fallback, Logger log) {
        long t = Punishments.length(y.getString(key));
        if (t < 0) {
            log.warning("sohbet.yml: " + key + " anlaşılamadı: \"" + y.getString(key) + "\" (örnek: 30m, 12h, 7d, 0). Şimdilik " + (fallback == 0 ? "0" : Punishments.format(fallback)) + ".");
            return fallback;
        }
        return t;
    }

    /** @param before kacinci kez: daha once kac kez kendiliginden susturuldu */
    public long grown(long ms, int before) {
        if (ms <= 0 || factor <= 1) {
            return ms;
        }
        double t = ms * Math.pow(factor, Math.min(before, 30));
        return longest > 0 && t > longest ? Math.max(ms, longest) : (long) t;
    }

    public static ChatRules load(JavaPlugin plugin) throws IOException, InvalidConfigurationException {
        boolean fresh = !new File(plugin.getDataFolder(), "sohbet.yml").exists();
        YamlConfiguration y = ConfigFile.load(plugin, "sohbet.yml");
        File old = new File(plugin.getDataFolder().getParentFile(), "MutePlugin/config.yml");
        if (fresh && old.isFile()) {
            List<String> lines = carry(old, plugin.getLogger());
            if (!lines.isEmpty()) {
                File f = new File(plugin.getDataFolder(), "sohbet.yml");
                Files.write(f.toPath(), replaceWords(Files.readAllLines(f.toPath(), StandardCharsets.UTF_8), lines), StandardCharsets.UTF_8);
                y = ConfigFile.load(plugin, "sohbet.yml");
                plugin.getLogger().info("MutePlugin'in " + lines.size() + " yasaklı kelimesi sohbet.yml dosyasına alındı.");
            }
        }
        return new ChatRules(y, plugin.getLogger());
    }

    /** MutePlugin'in kelime listesi, bizim bicimimizde. Okunamazsa bos. */
    static List<String> carry(File old, Logger log) {
        List<String> out = new ArrayList<>();
        try {
            YamlConfiguration y = new YamlConfiguration();
            y.loadFromString(new String(Files.readAllBytes(old.toPath()), StandardCharsets.UTF_8));
            for (Map<?, ?> m : y.getMapList("auto-mute.words")) {
                String w = text(m.get("word")), t = text(m.get("duration")), why = text(m.get("reason"));
                if (!w.isEmpty()) {
                    out.add("    - { kelime: " + quote(w) + ", sure: " + (Punishments.length(t) >= 0 ? t : "1h") + ", sebep: " + quote(why.isEmpty() ? "Küfür" : why) + " }");
                }
            }
        } catch (IOException | InvalidConfigurationException | RuntimeException e) {
            log.warning("MutePlugin/config.yml okunamadı, hazır kelime listesi kullanılıyor: " + e.getMessage());
            out.clear();
        }
        return out;
    }

    private static String quote(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    /** Kendi listesinde olmayan hazir kelimeler de kalir. */
    static List<String> replaceWords(List<String> file, List<String> mine) {
        List<String> out = new ArrayList<>();
        boolean in = false;
        Set<String> had = new HashSet<>();
        mine.forEach(l -> had.add(word(l)));
        for (String line : file) {
            if (in && line.startsWith("    - ") && had.contains(word(line))) {
                continue;
            }
            in = line.equals("  kelimeler:") || in && line.startsWith("    - ");
            out.add(line);
            if (line.equals("  kelimeler:")) {
                out.addAll(mine);
            }
        }
        return out;
    }

    private static String word(String line) {
        return ChatFilter.normalize(line.replaceFirst("^.*?kelime: \"", "").replaceFirst("\", sure.*$", "")).trim();
    }
}
