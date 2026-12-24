package org.jestron.roseac.discord;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import org.jestron.roseac.config.ConfigFile;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** discord-gorunum.yml: kartlarin, dugmelerin ve formlarin gorunusu. Giden iletiye en sonda, arka planda uygulanir. */
public final class Skin {

    private static final Pattern MARK = Pattern.compile("\\{([^{}\\n]{1,60})\\}");
    private static final List<String> STYLES = Arrays.asList("", "mavi", "gri", "yesil", "kirmizi");

    private static final class Card {
        String title = "{baslik}";
        String text = "{metin}";
        String footer;
        String image = "";
        String thumbnail = "";
        int color = -1;
        final Set<String> hidden = new HashSet<>();
        final Map<String, String> names = new HashMap<>();
    }

    private static final class Button {
        String text = "{yazi}";
        JsonObject emoji;
        int style;
    }

    private final Map<Integer, Integer> colors = new HashMap<>();
    private final Map<String, Card> cards = new HashMap<>();
    private final Map<String, Button> buttons = new HashMap<>();
    private final Map<String, String> words = new LinkedHashMap<>();
    private boolean author = true;
    private boolean head = true;
    private boolean date = true;
    private boolean icons = true;
    private String footer = "{alt}";

    Skin() {
    }

    Skin(YamlConfiguration y, Logger log) {
        String[] names = {"kirmizi", "turuncu", "koyu", "yesil", "gri"};
        int[] own = {Look.RED, Look.AMBER, Look.DARK, Look.GREEN, Look.GRAY};
        ConfigurationSection s = y.getConfigurationSection("renkler");
        for (int i = 0; s != null && i < own.length; i++) {
            int c = color(s.getString(names[i]), "renkler." + names[i], log);
            if (c >= 0) {
                colors.put(own[i], c);
            }
        }
        author = y.getBoolean("ad-satiri", true);
        head = y.getBoolean("oyuncu-kafasi", true);
        date = y.getBoolean("tarih", true);
        icons = y.getBoolean("dugme-simgesi", true);
        footer = String.valueOf(y.getString("alt-yazi", "{alt}"));
        s = y.getConfigurationSection("yazilar");
        if (s != null) {
            // Nokta YAML yolunu boler: "bak..." gibi yazilar icin deger haritasi okunur
            flat("", s.getValues(false), words);
        }
        s = y.getConfigurationSection("kartlar");
        for (String id : s == null ? new HashSet<String>() : s.getKeys(false)) {
            ConfigurationSection k = s.getConfigurationSection(id);
            if (k == null) {
                continue;
            }
            Card c = new Card();
            c.title = k.getString("baslik", c.title);
            c.text = k.getString("metin", c.text);
            c.footer = k.getString("alt-yazi");
            c.image = url(k.getString("resim", ""), id + ".resim", log);
            c.thumbnail = url(k.getString("kucuk-resim", ""), id + ".kucuk-resim", log);
            c.color = color(k.getString("renk"), "kartlar." + id + ".renk", log);
            c.hidden.addAll(k.getStringList("gizle"));
            ConfigurationSection n = k.getConfigurationSection("adlar");
            if (n != null) {
                flat("", n.getValues(false), c.names);
            }
            cards.put(id, c);
        }
        s = y.getConfigurationSection("dugmeler");
        for (String id : s == null ? new HashSet<String>() : s.getKeys(false)) {
            ConfigurationSection k = s.getConfigurationSection(id);
            if (k == null) {
                continue;
            }
            Button b = new Button();
            b.text = k.getString("yazi", b.text);
            String e = k.getString("simge", "").trim(), r = k.getString("renk", "").trim();
            b.emoji = TicketDesk.emoji(e);
            if (b.emoji == null && !e.isEmpty()) {
                log.warning("discord-gorunum.yml: dugmeler." + id + ".simge bir emoji değil: \"" + e + "\"");
            }
            b.style = Math.max(0, STYLES.indexOf(r));
            if (!r.isEmpty() && b.style == 0) {
                log.warning("discord-gorunum.yml: dugmeler." + id + ".renk anlaşılamadı: \"" + r + "\" (mavi, gri, yesil, kirmizi)");
            }
            buttons.put(id, b);
        }
    }

    private static void flat(String at, Map<String, Object> from, Map<String, String> to) {
        for (Map.Entry<String, Object> e : from.entrySet()) {
            if (e.getValue() instanceof ConfigurationSection) {
                flat(at + e.getKey() + "/", ((ConfigurationSection) e.getValue()).getValues(false), to);
            } else if (e.getValue() != null && !e.getKey().isEmpty()) {
                to.put(at + e.getKey(), String.valueOf(e.getValue()));
            }
        }
    }

    private static int color(String s, String key, Logger log) {
        if (s == null || s.trim().isEmpty()) {
            return -1;
        }
        String hex = s.trim().replace("#", "");
        if (!hex.matches("[0-9a-fA-F]{6}")) {
            log.warning("discord-gorunum.yml: " + key + " anlaşılamadı: \"" + s + "\" (örnek: \"#5865F2\")");
            return -1;
        }
        return Integer.parseInt(hex, 16);
    }

    private static String url(String s, String key, Logger log) {
        String u = s.trim();
        if (u.isEmpty() || u.matches("https?://[^\\s\"<>]{4,2000}")) {
            return u;
        }
        log.warning("discord-gorunum.yml: kartlar." + key + " bir resim adresi değil: \"" + u + "\"");
        return "";
    }

    public static Skin load(JavaPlugin plugin) throws IOException, InvalidConfigurationException {
        YamlConfiguration y = ConfigFile.load(plugin, "discord-gorunum.yml", '\u0001');
        y.setDefaults(new YamlConfiguration());
        return new Skin(y, plugin.getLogger());
    }

    /** Adlari degistirilen yazilar. */
    String words(String s) {
        String t = s;
        for (Map.Entry<String, String> e : words.entrySet()) {
            t = t.replace(e.getKey(), e.getValue());
        }
        return t;
    }

    private static String fill(String template, Map<String, String> values) {
        if (template.indexOf('{') < 0) {
            return template;
        }
        Matcher m = MARK.matcher(template);
        StringBuffer b = new StringBuffer();
        while (m.find()) {
            // Kartta o an olmayan alan bos gecer; taninmayan ad oldugu gibi kalir
            String v = values.get(m.group(1));
            m.appendReplacement(b, Matcher.quoteReplacement(v == null ? values.containsKey(m.group(1)) ? "" : m.group() : v));
        }
        return m.appendTail(b).toString();
    }

    private static String text(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : "";
    }

    /** Karta gorunusunu verir; verilen nesne degismez. */
    JsonObject card(JsonObject in, String id) {
        JsonObject out = new JsonObject();
        for (Map.Entry<String, JsonElement> e : in.entrySet()) {
            out.add(e.getKey(), e.getValue());
        }
        Card c = cards.getOrDefault(id, new Card());
        Map<String, String> v = new HashMap<>();
        v.put("baslik", text(in, "title"));
        v.put("metin", text(in, "description"));
        v.put("alt", text(Json.child(in, "footer"), "text"));
        v.put("ad", Look.name());
        JsonArray fields = new JsonArray();
        for (JsonElement e : Json.list(in, "fields")) {
            JsonObject f = e.getAsJsonObject();
            String name = text(f, "name"), shown = c.names.getOrDefault(name, name);
            v.put(name, text(f, "value"));
            if (!c.hidden.contains("*") && !c.hidden.contains(name)) {
                fields.add(shown.equals(name) ? f : Json.object("name", shown.isEmpty() ? "\u200b" : Look.cut(shown, 256), "value", f.get("value"), "inline", f.get("inline")));
            }
        }
        put(out, "title", Look.cut(fill(c.title, v).trim(), 256));
        put(out, "description", Look.cut(fill(c.text, v).trim(), 4000));
        if (fields.size() > 0) {
            out.add("fields", fields);
        } else {
            out.remove("fields");
        }
        String low = fill(c.footer == null ? footer : c.footer, v).trim();
        out.remove("footer");
        if (!low.isEmpty()) {
            out.add("footer", Json.object("text", Look.cut(low, 2000)));
        }
        int own = in.has("color") ? in.get("color").getAsInt() : Look.RED;
        out.addProperty("color", c.color >= 0 ? c.color : colors.getOrDefault(own, own));
        if (!author) {
            out.remove("author");
        }
        if (!head) {
            out.remove("thumbnail");
        }
        if (!date) {
            out.remove("timestamp");
        }
        if (!c.image.isEmpty() && !in.has("image")) {
            out.add("image", Json.object("url", c.image));
        }
        if (!c.thumbnail.isEmpty()) {
            out.add("thumbnail", Json.object("url", c.thumbnail));
        }
        if (!out.has("title") && !out.has("description") && !out.has("fields") && !out.has("image")) {
            // Discord bos karti reddeder
            put(out, "title", text(in, "title"));
            put(out, "description", text(in, "description"));
            if (in.has("fields")) {
                out.add("fields", in.get("fields"));
            }
        }
        int size = text(out, "title").length() + text(out, "description").length() + low.length();
        for (JsonElement e : Json.list(out, "fields")) {
            size += text(e.getAsJsonObject(), "name").length() + text(e.getAsJsonObject(), "value").length();
        }
        if (size > 5800) {
            // Butun kart en cok 6000 harf
            put(out, "description", Look.cut(text(out, "description"), Math.max(100, text(out, "description").length() - (size - 5800))));
        }
        return out;
    }

    private static void put(JsonObject o, String key, String s) {
        if (s.isEmpty()) {
            o.remove(key);
        } else {
            o.addProperty(key, s);
        }
    }

    /** "rac|destek|12|ustlen" -> "destek-ustlen", yoksa "destek". */
    private Button find(String custom) {
        String[] p = custom.split("\\|", 4);
        if (p.length < 2 || !Look.ID.equals(p[0] + "|")) {
            return null;
        }
        Button b = p.length < 4 ? null : buttons.get(p[1] + "-" + p[3].replaceAll("\\d+$", ""));
        return b == null ? buttons.get(p[1]) : b;
    }

    JsonObject button(JsonObject in) {
        Button b = find(text(in, "custom_id"));
        if (b == null && icons) {
            return in;
        }
        JsonObject out = new JsonObject();
        for (Map.Entry<String, JsonElement> e : in.entrySet()) {
            out.add(e.getKey(), e.getValue());
        }
        String label = text(in, "label");
        if (b != null) {
            Map<String, String> v = new HashMap<>();
            v.put("yazi", label);
            v.put("ad", Look.name());
            String t = fill(b.text, v).trim();
            label = t.isEmpty() ? label : t;
            out.addProperty("label", Look.cut(label, 80));
            if (b.emoji != null) {
                out.add("emoji", b.emoji);
            }
            if (b.style > 0) {
                out.addProperty("style", b.style);
            }
        }
        if (!icons && !label.isEmpty()) {
            out.remove("emoji");
        }
        return out;
    }

    /** Birim testi icin. */
    static Skin of(String yaml, Logger log) throws InvalidConfigurationException {
        YamlConfiguration y = new YamlConfiguration();
        y.options().pathSeparator('\u0001');
        y.loadFromString(yaml);
        return new Skin(y, log);
    }

    List<String> ids() {
        return new ArrayList<>(cards.keySet());
    }
}
