package org.jestron.roseac.config;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** yardim.yml: /roseac help menusunun konulari ve adimlari. */
public final class Guide {

    /** Bir konudaki tek adim. */
    public static final class Step {
        public final String title;
        public final String icon;
        public final List<String> text;
        /** Tiklaninca sohbete yazilmaya hazir gelen komut; bossa yok. */
        public final String command;
        /** Tiklaninca acilan yer: menu, duzey, oyuncular, hareket ... ya da baska bir konu; bossa yok. */
        public final String open;

        public Step(String title, String icon, List<String> text, String command, String open) {
            this.title = title;
            this.icon = icon;
            this.text = text;
            this.command = command;
            this.open = open;
        }
    }

    /** Menude tek simgeyle gosterilen konu. */
    public static final class Topic {
        public final String id;
        public final String title;
        public final String icon;
        /** Cam rengi: LIME, RED, LIGHT_BLUE ... */
        public final String color;
        public final List<String> about;
        public final List<Step> steps;

        public Topic(String id, String title, String icon, String color, List<String> about, List<Step> steps) {
            this.id = id;
            this.title = title;
            this.icon = icon;
            this.color = color;
            this.about = about;
            this.steps = steps;
        }
    }

    public final List<Topic> topics;

    private Guide(YamlConfiguration y) {
        List<Topic> out = new ArrayList<>();
        for (Map<?, ?> t : y.getMapList("konular")) {
            List<Step> steps = new ArrayList<>();
            Object list = t.get("adimlar");
            if (list instanceof List) {
                for (Object o : (List<?>) list) {
                    if (o instanceof Map) {
                        Map<?, ?> s = (Map<?, ?>) o;
                        steps.add(new Step(color(s.get("ad")), plain(s.get("simge"), "PAPER"), lines(s.get("metin")), plain(s.get("komut"), ""), plain(s.get("ac"), "")));
                    }
                }
            }
            out.add(new Topic(plain(t.get("kimlik"), "konu" + out.size()), color(t.get("ad")), plain(t.get("simge"), "BOOK"),
                    plain(t.get("renk"), "PINK"), lines(t.get("ozet")), steps));
        }
        topics = Collections.unmodifiableList(out);
    }

    public static Guide load(JavaPlugin plugin) throws IOException, InvalidConfigurationException {
        return new Guide(ConfigFile.load(plugin, "yardim.yml"));
    }

    public static Guide of(YamlConfiguration y) {
        return new Guide(y);
    }

    public Topic topic(String id) {
        for (Topic t : topics) {
            if (t.id.equalsIgnoreCase(id)) {
                return t;
            }
        }
        return null;
    }

    private static String plain(Object o, String fallback) {
        return o == null ? fallback : String.valueOf(o).trim();
    }

    private static String color(Object o) {
        return Messages.color(plain(o, ""));
    }

    private static List<String> lines(Object o) {
        List<String> out = new ArrayList<>();
        if (o instanceof List) {
            for (Object x : (List<?>) o) {
                out.add(Messages.color(String.valueOf(x)));
            }
        } else if (o != null) {
            out.add(color(o));
        }
        return out;
    }
}
