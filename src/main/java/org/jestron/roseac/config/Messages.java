package org.jestron.roseac.config;

import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** messages.yml: butun metinler, & ve &#RRGGBB renkleriyle. */
public final class Messages {

    private static final Pattern HEX = Pattern.compile("&#([0-9a-fA-F]{6})");

    /** Sira onemli: once disaridaki acilir. */
    private static final String[] SHARED = {"onek", "logo", "baslik", "gul"};

    private final YamlConfiguration yaml;

    Messages(YamlConfiguration yaml) {
        this.yaml = yaml;
    }

    public static Messages load(JavaPlugin plugin) throws IOException, InvalidConfigurationException {
        return new Messages(ConfigFile.load(plugin, "messages.yml"));
    }

    public static String color(String s) {
        Matcher m = HEX.matcher(s);
        StringBuffer b = new StringBuffer();
        while (m.find()) {
            StringBuilder hex = new StringBuilder("\u00a7x");
            for (char c : m.group(1).toCharArray()) {
                hex.append('\u00a7').append(c);
            }
            m.appendReplacement(b, hex.toString());
        }
        m.appendTail(b);
        return ChatColor.translateAlternateColorCodes('&', b.toString());
    }

    /** {gul}, {logo}, {baslik} ve {onek}: her metinde gecebilen ortak parcalar; logo gulu, onek de logoyu icerir. */
    private String expand(String s) {
        for (String k : SHARED) {
            if (s.contains("{" + k + "}")) {
                String v = yaml.getString(k);
                s = s.replace("{" + k + "}", v == null ? "" : v);
            }
        }
        return s;
    }

    private static String fill(String s, Object... args) {
        for (int i = 0; i + 1 < args.length; i += 2) {
            s = s.replace("{" + args[i] + "}", String.valueOf(args[i + 1]));
        }
        return s;
    }

    /** Liste yazilmis ileti satir satir okunur; getString listeyi "[a, b]" diye tek satira cevirir. */
    private String raw(String key) {
        String s = yaml.isList(key) ? String.join("\n", yaml.getStringList(key)) : yaml.getString(key);
        return s == null ? key : s;
    }

    /** @param args ad, deger, ad, deger... */
    public String text(String key, Object... args) {
        return fill(color(expand(raw(key))), args);
    }

    /** Oneksiz: baska bir iletinin icine gomulurken. */
    public String bare(String key, Object... args) {
        return fill(color(expand(raw(key).replace("{onek}", ""))), args);
    }

    /** Oneksiz ve renksiz: konsol, Discord. */
    public String plain(String key, Object... args) {
        return ChatColor.stripColor(bare(key, args));
    }

    public List<String> lines(String key, Object... args) {
        List<String> out = new ArrayList<>();
        for (String s : yaml.getStringList(key)) {
            out.add(fill(color(expand(s)), args));
        }
        return out;
    }

    public void send(CommandSender to, String key, Object... args) {
        String t = text(key, args);
        if (!t.isEmpty()) {
            to.sendMessage(t.split("\n"));
        }
    }
}
