package org.jestron.roseac.discord;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Discord hesabi - Minecraft hesabi eslemeleri (discord-hesaplar.yml) ve tek kullanimlik kodlar. */
public final class Links {

    /** Bir esleme. */
    static final class Link {
        UUID player;
        String name;
        String discord;
        String account;
        /** Bu oyuncuya onceden bagli olan baska Discord hesabi; yoksa null. */
        String previous;
    }

    private static final class Code {
        UUID player;
        String name;
        long until;
    }

    private static final class Tries {
        int wrong;
        long until;
    }

    static final long CODE_LIFE = 300_000L;
    private static final int MAX_WRONG = 5;
    /** Karisan harfler (0/O, 1/I/L) yok. */
    private static final String LETTERS = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";

    private final File file;
    private final SecureRandom random = new SecureRandom();
    private final Map<UUID, Link> links = new LinkedHashMap<>();
    private final Map<String, Code> codes = new HashMap<>();
    private final Map<String, Tries> tries = new HashMap<>();

    Links(File file) throws IOException, InvalidConfigurationException {
        this.file = file;
        if (!file.exists()) {
            return;
        }
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
        for (String key : y.getKeys(false)) {
            ConfigurationSection s = y.getConfigurationSection(key);
            if (s == null) {
                continue;
            }
            try {
                Link l = new Link();
                l.player = UUID.fromString(key);
                l.name = s.getString("oyuncu", "?");
                l.discord = s.getString("discord", "");
                l.account = s.getString("hesap", "?");
                links.put(l.player, l);
            } catch (IllegalArgumentException ignored) {
                // Elle bozulmus satir
            }
        }
    }

    private void save() throws IOException {
        YamlConfiguration y = new YamlConfiguration();
        for (Link l : links.values()) {
            String k = l.player.toString();
            y.set(k + ".oyuncu", l.name);
            y.set(k + ".discord", l.discord);
            y.set(k + ".hesap", l.account);
        }
        Path temp = file.toPath().resolveSibling(file.getName() + ".yeni");
        Files.createDirectories(temp.getParent());
        Files.write(temp, y.saveToString().getBytes(StandardCharsets.UTF_8));
        Files.move(temp, file.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    synchronized int size() {
        return links.size();
    }

    synchronized Link of(UUID player) {
        return links.get(player);
    }

    synchronized Link of(String discord) {
        for (Link l : links.values()) {
            if (l.discord.equals(discord)) {
                return l;
            }
        }
        return null;
    }

    /** Oyuncu adiyla; cevrimdisi oyuncu icin. */
    synchronized Link named(String player) {
        for (Link l : links.values()) {
            if (l.name.equalsIgnoreCase(player)) {
                return l;
            }
        }
        return null;
    }

    /** Oyuncunun yeni kodu; eskisi gecersiz olur. */
    synchronized String code(UUID player, String name) {
        long now = System.currentTimeMillis();
        codes.values().removeIf(c -> c.until < now || c.player.equals(player));
        String text;
        do {
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < 6; i++) {
                b.append(LETTERS.charAt(random.nextInt(LETTERS.length())));
            }
            text = b.toString();
        } while (codes.containsKey(text));
        Code c = new Code();
        c.player = player;
        c.name = name;
        c.until = now + CODE_LIFE;
        codes.put(text, c);
        return text;
    }

    /** Kodu deneyenin cok fazla yanlisi var mi. */
    synchronized boolean tooMany(String discord) {
        Tries t = tries.get(discord);
        return t != null && t.wrong >= MAX_WRONG && t.until > System.currentTimeMillis();
    }

    /** @return eslenen hesap; kod yanlis ya da suresi dolmussa null */
    synchronized Link redeem(String code, String discord, String account) throws IOException {
        long now = System.currentTimeMillis();
        tries.values().removeIf(t -> t.until < now);
        if (tooMany(discord)) {
            return null;
        }
        Code c = codes.remove(code.trim().toUpperCase(Locale.ROOT));
        if (c == null || c.until < now) {
            Tries t = tries.computeIfAbsent(discord, k -> new Tries());
            t.wrong++;
            t.until = now + 600_000L;
            return null;
        }
        tries.remove(discord);
        // Bir Discord hesabi tek oyuncuya baglanir
        links.values().removeIf(l -> l.discord.equals(discord));
        Link l = new Link();
        l.player = c.player;
        l.name = c.name;
        l.discord = discord;
        l.account = account;
        Link before = links.put(l.player, l);
        l.previous = before == null || before.discord.equals(discord) ? null : before.discord;
        save();
        return l;
    }

    /** @return kaldirilan esleme ya da null */
    synchronized Link remove(UUID player) throws IOException {
        Link l = links.remove(player);
        if (l != null) {
            save();
        }
        return l;
    }
}
