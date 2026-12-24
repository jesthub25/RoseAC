package org.jestron.roseac.config;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;

/** yetki-siniri.yml */
public final class LimitRules {

    public enum Kind {
        BAN, MUTE, ATMA, AF;

        public String key() {
            return name().toLowerCase(Locale.ENGLISH);
        }
    }

    /** Son {@code span} ms icinde en cok {@code count}. */
    public static final class Rule {
        public final int count;
        public final long span;

        Rule(int count, long span) {
            this.count = count;
            this.span = span;
        }
    }

    public static final class Group {
        /** Bos: herkese uyan. */
        public final String name;
        public final Set<String> roles = new HashSet<>();
        final Map<Kind, List<Rule>> rules = new EnumMap<>(Kind.class);
        long ban;
        long mute;

        Group(String name) {
            this.name = name;
        }

        public List<Rule> of(Kind k) {
            return rules.getOrDefault(k, Collections.<Rule>emptyList());
        }

        /** Verebilecegi en uzun ceza (ms); 0 = sinirsiz. */
        public long longest(Kind k) {
            return k == Kind.BAN ? ban : k == Kind.MUTE ? mute : 0;
        }
    }

    /** Kayitlar bundan eski olamaz. */
    public static final long OLDEST = 30 * 86_400_000L;

    public final boolean active;
    public final Group base = new Group("");
    public final List<Group> groups = new ArrayList<>();

    LimitRules(YamlConfiguration y, Logger log) {
        active = y.getBoolean("aktif");
        read(base, null, y, log);
        ConfigurationSection all = y.getConfigurationSection("gruplar");
        for (String name : all == null ? Collections.<String>emptySet() : all.getKeys(false)) {
            ConfigurationSection s = all.getConfigurationSection(name);
            if (s != null) {
                Group g = new Group(name.toLowerCase(Locale.ENGLISH));
                read(g, base, s, log);
                for (String id : s.getStringList("discord-roller")) {
                    g.roles.add(id.replaceAll("\\D", ""));
                }
                g.roles.remove("");
                groups.add(g);
            }
        }
    }

    private static void read(Group g, Group base, ConfigurationSection s, Logger log) {
        String at = base == null ? "" : "gruplar." + g.name + ".";
        for (Kind k : Kind.values()) {
            if (!s.contains(k.key())) {
                g.rules.put(k, base == null ? new ArrayList<>() : base.of(k));
                continue;
            }
            List<Rule> out = new ArrayList<>();
            for (String x : s.isList(k.key()) ? s.getStringList(k.key()) : Arrays.asList(String.valueOf(s.get(k.key())).split("\\s*,\\s*"))) {
                Rule r = rule(x);
                if (r != null) {
                    out.add(r);
                } else if (!x.trim().isEmpty()) {
                    log.warning("yetki-siniri.yml: " + at + k.key() + " anlaşılamadı: \"" + x + "\" (örnek: \"10/1h\")");
                }
            }
            g.rules.put(k, out);
        }
        g.ban = longest(s, "en-uzun-ban", base == null ? 0 : base.ban, at, log);
        g.mute = longest(s, "en-uzun-mute", base == null ? 0 : base.mute, at, log);
    }

    private static long longest(ConfigurationSection s, String key, long fallback, String at, Logger log) {
        if (!s.contains(key)) {
            return fallback;
        }
        long ms = Punishments.length(String.valueOf(s.get(key)));
        if (ms < 0) {
            log.warning("yetki-siniri.yml: " + at + key + " anlaşılamadı: \"" + s.get(key) + "\" (örnek: 30d; 0 = karışma)");
        }
        return Math.max(0, ms);
    }

    /** @return anlasilmazsa null */
    static Rule rule(String s) {
        String[] p = s.trim().split("\\s*/\\s*", 2);
        long span = p.length < 2 ? 0 : Punishments.duration(p[1].matches("[a-zA-Z].*") ? "1" + p[1] : p[1]);
        return !p[0].matches("\\d{1,5}") || span <= 0 ? null : new Rule(Integer.parseInt(p[0]), Math.min(OLDEST, span));
    }

    public static LimitRules load(JavaPlugin plugin) throws IOException, InvalidConfigurationException {
        YamlConfiguration y = ConfigFile.load(plugin, "yetki-siniri.yml");
        // Silinen sinir jar'dakinden geri gelmesin
        y.setDefaults(new YamlConfiguration());
        return new LimitRules(y, plugin.getLogger());
    }
}
