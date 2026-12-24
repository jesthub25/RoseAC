package org.jestron.roseac.config;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.logging.Logger;

/** ceza-menusu.yml: hazir sebepler ve tekrarladikca agirlasan cezalari. */
public final class Penalties {

    public enum Kind { UYARI, KICK, MUTE, BAN }

    /** Tek basamak. */
    public static final class Step {
        public final Kind kind;
        /** Mute ve banda sure (ms); 0 = suresiz. */
        public final long ms;

        Step(Kind kind, long ms) {
            this.kind = kind;
            this.ms = ms;
        }

        /** Bu basamagi uygulamak icin gereken izin. */
        public String permission() {
            return kind == Kind.BAN ? "roseac.ban" : kind == Kind.MUTE ? "roseac.mute" : "roseac.ceza";
        }
    }

    /** Hazir sebep. */
    public static final class Cause {
        public final String id;
        public final String title;
        public final String icon;
        /** Sicile ve oyuncuya yazilan; onceki cezalar bununla sayilir. */
        public final String reason;
        public final List<Step> steps = new ArrayList<>();

        Cause(String id, String title, String icon, String reason) {
            this.id = id;
            this.title = title;
            this.icon = icon;
            this.reason = reason;
        }

        /** @param before onceki ceza sayisi. Son basamaktan sonra hep o */
        public int next(int before) {
            return Math.max(0, Math.min(before, steps.size() - 1));
        }
    }

    /** Onceki cezalar bu kadar geriye sayilir (ms); 0 = hepsi. */
    public final long memory;
    public final List<Cause> causes = new ArrayList<>();

    Penalties(YamlConfiguration y, Logger log) {
        long t = Punishments.length(y.getString("hatirlama"));
        if (t < 0) {
            log.warning("ceza-menusu.yml: hatirlama anlaşılamadı: \"" + y.getString("hatirlama") + "\". Şimdilik 90 gün.");
            t = 90 * 86_400_000L;
        }
        memory = t;
        ConfigurationSection all = y.getConfigurationSection("sebepler");
        if (all == null) {
            return;
        }
        for (String id : all.getKeys(false)) {
            ConfigurationSection c = all.getConfigurationSection(id);
            if (c == null) {
                continue;
            }
            Cause x = new Cause(id, c.getString("ad", id), c.getString("simge", "PAPER"), c.getString("sebep", id).trim());
            for (String s : c.getStringList("cezalar")) {
                Step step = step(s);
                if (step == null) {
                    log.warning("ceza-menusu.yml: " + id + " içindeki ceza anlaşılamadı: \"" + s + "\" (örnek: uyari, kick, mute:1h, ban:7d, ban:0)");
                } else if (x.steps.size() < 9) {
                    x.steps.add(step);
                }
            }
            if (!x.steps.isEmpty() && causes.size() < 28) {
                causes.add(x);
            }
        }
    }

    static Step step(String s) {
        String[] p = s.trim().toLowerCase(Locale.ROOT).split("\\s*:\\s*", 2);
        String kind = p[0].replace('ı', 'i');
        if (p.length == 1) {
            return kind.equals("uyari") ? new Step(Kind.UYARI, 0) : kind.equals("kick") || kind.equals("at") ? new Step(Kind.KICK, 0) : null;
        }
        long ms = Punishments.length(p[1]);
        return ms < 0 ? null : kind.equals("mute") ? new Step(Kind.MUTE, ms) : kind.equals("ban") ? new Step(Kind.BAN, ms) : null;
    }

    public static Penalties load(JavaPlugin plugin) throws IOException, InvalidConfigurationException {
        YamlConfiguration y = ConfigFile.load(plugin, "ceza-menusu.yml");
        // Silinen hazir sebep jar'dakinden geri gelmesin
        y.setDefaults(new YamlConfiguration());
        return new Penalties(y, plugin.getLogger());
    }
}
