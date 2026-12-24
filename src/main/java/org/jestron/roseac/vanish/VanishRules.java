package org.jestron.roseac.vanish;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import org.jestron.roseac.config.BanRules;
import org.jestron.roseac.config.ConfigFile;
import org.jestron.roseac.config.YamlEditor;

import java.io.IOException;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;

/** vanish.yml */
public final class VanishRules {

    public final BanRules.Take commands;
    final boolean fly;
    final boolean pickup;
    final boolean drop;
    final boolean damage;
    final boolean hit;
    final boolean hitMobs;
    /** Blok koyma, kirma ve dunyayi degistiren butun esyalar. */
    final boolean build;
    /** Kapi, dugme, binek, koylu. */
    final boolean touch;
    final boolean shoot;
    final boolean quietChests;
    final boolean fakeMessages;
    final boolean tellStaff;
    final boolean onJoin;
    final boolean reminder;
    /** Sohbete yazmak icin basina konacak isaret; bossa sohbet serbest. */
    final String chatMark;
    /** Ilk kelimesi oyuncu adi olan komutlar: gizli yetkili bunlarda yok sayilir. */
    final Set<String> nameCommands;
    final Set<String> replies;

    private final Set<VanishOption> on = EnumSet.noneOf(VanishOption.class);

    VanishRules(YamlConfiguration y, Logger log) {
        commands = BanRules.take(y, "vanish.yml", log);
        fly = y.getBoolean("ucus");
        pickup = y.getBoolean("esya-al");
        drop = y.getBoolean("esya-at");
        damage = y.getBoolean("hasar-al");
        hit = y.getBoolean("oyuncuya-vur");
        hitMobs = y.getBoolean("canliya-vur");
        build = y.getBoolean("blok");
        touch = y.getBoolean("etkilesim");
        shoot = y.getBoolean("firlat");
        quietChests = y.getBoolean("sessiz-sandik");
        fakeMessages = y.getBoolean("sahte-giris-cikis");
        tellStaff = y.getBoolean("yetkililere-bildir");
        onJoin = y.getBoolean("giriste-gizli");
        reminder = y.getBoolean("hatirlatma");
        chatMark = String.valueOf(y.getString("sohbet-isareti")).trim();
        for (VanishOption o : VanishOption.values()) {
            if (o == VanishOption.CHAT ? chatMark.isEmpty() : y.getBoolean(o.key)) {
                on.add(o);
            }
        }
        nameCommands = names(y.getStringList("oyuncu-komutlari"));
        replies = names(y.getStringList("cevap-komutlari"));
    }

    /** Menudeki ayarin degeri; true: serbest ya da acik. */
    public boolean get(VanishOption o) {
        return on.contains(o);
    }

    /**
     * Ayarlari aciklamalari bozmadan dosyaya yazar.
     *
     * @param mark sohbet yeniden yasaklaninca konacak isaret
     */
    public static List<String> write(List<String> lines, Map<VanishOption, Boolean> values, String mark) {
        for (Map.Entry<VanishOption, Boolean> e : values.entrySet()) {
            String v = e.getKey() != VanishOption.CHAT ? String.valueOf(e.getValue()) : e.getValue() ? "\"\"" : "\"" + mark.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
            lines = YamlEditor.setTop(lines, e.getKey().key, v);
        }
        return lines;
    }

    public String chatMark() {
        return chatMark;
    }

    public boolean tellStaff() {
        return tellStaff;
    }

    private static Set<String> names(List<String> list) {
        Set<String> out = new HashSet<>();
        for (String s : list) {
            out.add(s.trim().replaceFirst("^/", "").toLowerCase(Locale.ROOT));
        }
        return out;
    }

    public static VanishRules load(JavaPlugin plugin) throws IOException, InvalidConfigurationException {
        return new VanishRules(ConfigFile.load(plugin, "vanish.yml"), plugin.getLogger());
    }
}
