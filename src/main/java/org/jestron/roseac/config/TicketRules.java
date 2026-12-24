package org.jestron.roseac.config;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/** destek.yml */
public final class TicketRules {

    public static final class Topic {
        public final String id;
        public final String name;
        public final String emoji;
        public final String about;
        public final String hint;
        /** Sikayet edilen oyuncu da sorulsun. */
        public final boolean target;
        /** Doluysa yalniz bunlar gorur. */
        public final Set<String> roles;
        public final String icon;

        Topic(String id, ConfigurationSection s, Set<String> roles) {
            this.id = id;
            this.name = cut(text(s, "ad", id), 40);
            this.emoji = text(s, "simge", "");
            this.about = cut(text(s, "aciklama", ""), 100);
            this.hint = cut(text(s, "soru", ""), 100);
            this.target = s.getBoolean("hedef-sor");
            this.roles = roles;
            this.icon = text(s, "esya", "PAPER");
        }
    }

    public final boolean active;
    public final String panel;
    public final String parent;
    public final String log;
    public final Set<String> roles;
    public final boolean ping;
    public final String title;
    public final String text;
    public final String placeholder;
    public final int color;
    /** Kisi basina acik talep. */
    public final int limit;
    /** Iki talep arasi (ms). */
    public final long wait;
    public final int files;
    public final boolean ownerCloses;
    public final boolean whisper;
    /** Yazismadaki dosyalar da ozel mesajla gitsin. */
    public final boolean whisperFiles;
    public final boolean rating;
    /** Yazilmazsa kapanma suresi (ms); 0 = kapanmaz. */
    public final long idle;
    public final Map<String, Topic> topics = new LinkedHashMap<>();

    TicketRules(YamlConfiguration y, Logger log) {
        panel = one(y, "panel-kanal", log);
        parent = one(y, "kategori", log);
        this.log = one(y, "kayit-kanal", log);
        roles = ids(y, "gorecek-roller", "gorecek-roller", log);
        ping = y.getBoolean("etiketle", true);
        title = cut(text(y, "panel-baslik", "Destek"), 200);
        text = cut(text(y, "panel-metin", "Aşağıdaki listeden konunu seç."), 3000);
        placeholder = cut(text(y, "panel-yazi", "Destek talebi oluştur"), 100);
        int c = 0xF5A623;
        String hex = text(y, "panel-renk", "").replace("#", "");
        if (hex.matches("[0-9a-fA-F]{6}")) {
            c = Integer.parseInt(hex, 16);
        } else if (!hex.isEmpty()) {
            log.warning("destek.yml: panel-renk anlaşılamadı: \"" + hex + "\" (örnek: \"#F5A623\")");
        }
        color = c;
        limit = Math.max(1, Math.min(20, y.getInt("kisi-basina", 2)));
        wait = Math.max(0, Math.min(86_400, y.getInt("bekleme", 30))) * 1000L;
        files = Math.max(0, Math.min(10, y.getInt("en-cok-dosya", 3)));
        ownerCloses = y.getBoolean("oyuncu-kapatabilir", true);
        whisper = y.getBoolean("ozel-mesaj", true);
        whisperFiles = y.getBoolean("ozel-mesaj-dosyalar", true);
        rating = y.getBoolean("puanlama", true);
        String s = text(y, "hareketsiz", "0");
        long t = Punishments.length(s);
        if (t < 0) {
            log.warning("destek.yml: hareketsiz anlaşılamadı: \"" + s + "\" (örnek: 3d, 48h, 0). Talepler kendiliğinden kapanmayacak.");
        }
        // Bir saatten kisa sure konusmanin ortasinda kapatirdi
        idle = t <= 0 ? 0 : Math.max(3_600_000L, t);
        ConfigurationSection all = y.getConfigurationSection("konular");
        for (String id : all == null ? new LinkedHashSet<String>() : all.getKeys(false)) {
            ConfigurationSection x = all.getConfigurationSection(id);
            if (x == null) {
                continue;
            }
            if (!id.matches("[a-z0-9_-]{1,20}")) {
                log.warning("destek.yml: konu kimliği yalnızca küçük harf, rakam, - ve _ olabilir (en çok 20): \"" + id + "\"");
            } else if (topics.size() == 25) {
                log.warning("destek.yml: Discord listesine en çok 25 konu sığar, \"" + id + "\" atlandı.");
            } else {
                topics.put(id, new Topic(id, x, ids(x, "roller", id + ".roller", log)));
            }
        }
        boolean on = y.getBoolean("aktif");
        if (on && topics.isEmpty()) {
            log.warning("destek.yml: hiç konu yok, destek talepleri kapalı.");
        }
        active = on && !topics.isEmpty();
    }

    private static String text(ConfigurationSection s, String key, String fallback) {
        Object o = s.get(key);
        return o == null ? fallback : String.valueOf(o).trim();
    }

    private static String cut(String s, int max) {
        return s.length() > max ? s.substring(0, s.offsetByCodePoints(0, s.codePointCount(0, max - 1))) + "\u2026" : s;
    }

    private static String id(String raw, String key, Logger log) {
        String s = raw.trim().replaceAll("^<[#@&!]*(\\d+)>$", "$1");
        if (s.isEmpty() || s.equals("null") || s.equals("0")) {
            return "";
        }
        if (!s.matches("\\d{15,21}")) {
            log.warning("destek.yml: " + key + " bir Discord ID'si değil: \"" + s + "\" (sağ tıkla > ID'yi kopyala; tırnak içinde yaz)");
            return "";
        }
        return s;
    }

    private static String one(YamlConfiguration y, String key, Logger log) {
        return id(text(y, key, ""), key, log);
    }

    private static Set<String> ids(ConfigurationSection s, String key, String shown, Logger log) {
        Set<String> out = new LinkedHashSet<>();
        List<String> all = s.isList(key) ? s.getStringList(key) : java.util.Arrays.asList(text(s, key, "").split("[,\\s]+"));
        for (String x : all) {
            String id = id(x, shown, log);
            if (!id.isEmpty()) {
                out.add(id);
            }
        }
        return out;
    }

    /** Liste bir kanala konmus: talep alinabiliyor. */
    public boolean ready() {
        return active && !panel.isEmpty();
    }

    /** Konuyu gorecek roller. @param fallback hic rol yazilmamissa */
    public Set<String> viewers(Topic t, Set<String> fallback) {
        return t != null && !t.roles.isEmpty() ? t.roles : !roles.isEmpty() ? roles : fallback;
    }

    public static TicketRules load(JavaPlugin plugin) throws IOException, InvalidConfigurationException {
        YamlConfiguration y = ConfigFile.load(plugin, "destek.yml");
        // Silinen hazir konu jar'dakinden geri gelmesin
        y.setDefaults(new YamlConfiguration());
        return new TicketRules(y, plugin.getLogger());
    }

    /**
     * Ayari yerinde degistirir, aciklamalar kalir.
     *
     * @param topic konu kimligi; ust seviye ayarsa null
     * @param value YAML yazimi
     */
    public static List<String> write(List<String> source, String topic, String key, String value) {
        List<String> lines = new ArrayList<>(source);
        String indent = topic == null ? "" : "    ";
        int from = 0, to = lines.size();
        if (topic != null) {
            int head = -1, all = -1;
            for (int i = 0; i < lines.size(); i++) {
                all = lines.get(i).startsWith("konular:") ? i : all;
                if (all >= 0 && lines.get(i).matches("\\s+['\"]?" + Pattern.quote(topic) + "['\"]?\\s*:\\s*(#.*)?")) {
                    head = i;
                    break;
                }
            }
            if (head < 0) {
                throw new IllegalArgumentException("konu bulunamadı: " + topic);
            }
            String own = lines.get(head).replaceAll("\\S.*", "");
            from = head + 1;
            to = from;
            while (to < lines.size() && (lines.get(to).trim().isEmpty() || lines.get(to).startsWith(own + " "))) {
                String l = lines.get(to++);
                if (!l.trim().isEmpty() && !l.trim().startsWith("#") && indent.equals("    ")) {
                    indent = l.replaceAll("\\S.*", "");
                }
            }
        }
        for (int i = from; i < to; i++) {
            if (lines.get(i).startsWith(indent + key + ":")) {
                lines.set(i, indent + key + ": " + value);
                // Alt alta yazilmis liste: eski satirlari ortada kalmasin
                while (i + 1 < lines.size() && lines.get(i + 1).matches("\\s*- .*")) {
                    lines.remove(i + 1);
                }
                return lines;
            }
        }
        lines.add(topic == null ? lines.size() : from, indent + key + ": " + value);
        return lines;
    }

    public static String list(Collection<String> ids) {
        return ids.isEmpty() ? "[]" : "[\"" + String.join("\", \"", ids) + "\"]";
    }
}
