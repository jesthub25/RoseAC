package org.jestron.roseac.config;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.logging.Logger;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ChatRulesTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private static List<String> file() {
        return new BufferedReader(new InputStreamReader(ChatRulesTest.class.getResourceAsStream("/sohbet.yml"), StandardCharsets.UTF_8)).lines().collect(Collectors.toList());
    }

    private static ChatRules of(List<String> lines) {
        YamlConfiguration y = new YamlConfiguration();
        try {
            y.loadFromString(String.join("\n", lines));
        } catch (InvalidConfigurationException e) {
            throw new AssertionError(e);
        }
        return new ChatRules(y, Logger.getAnonymousLogger());
    }

    public static ChatRules shipped() {
        return of(file());
    }

    /** @param pairs bolumun icinde degisecek satirlar: eski, yeni, eski, yeni... */
    public static ChatRules shipped(String section, String... pairs) {
        List<String> all = file();
        int at = all.indexOf(section + ":");
        for (int i = 0; i < pairs.length; i += 2) {
            int line = all.subList(at, all.size()).indexOf(pairs[i]);
            assertTrue(pairs[i], line > 0);
            all.set(at + line, pairs[i + 1]);
        }
        return of(all);
    }

    @Test
    public void shippedFile() {
        ChatRules r = shipped();
        assertEquals(BanRules.Take.OTO, r.commands);
        assertEquals(3_600_000L, r.fallback);
        assertTrue(r.swears && r.ads && r.spam && r.mutedWriting && !r.swearWhispers && !r.judge && r.key.isEmpty());
        assertTrue(r.mutedCommands.containsAll(Arrays.asList("msg", "me", "r")));
        assertEquals(18, r.filter.words().size());
        assertEquals(0, r.adMute);
        assertEquals(70, r.caps);
    }

    @Test
    public void repeatedOffencesGrow() {
        ChatRules r = shipped();
        long h = 3_600_000L;
        assertEquals(12 * h, r.grown(12 * h, 0));
        assertEquals(24 * h, r.grown(12 * h, 1));
        assertEquals(48 * h, r.grown(12 * h, 2));
        assertEquals("en uzun", 168 * h, r.grown(12 * h, 9));
        assertEquals("suresiz suresiz kalir", 0, r.grown(0, 3));
        assertEquals("listede daha uzun yazan kisalmaz", 720 * h, r.grown(720 * h, 1));
    }

    /** MutePlugin'den gelen liste: kendi kelimeleri ve sureleri kalir, ayni kelime iki kez olmaz. */
    @Test
    public void takesOverOldWords() throws Exception {
        File old = folder.newFile("config.yml");
        Files.write(old.toPath(), Arrays.asList("auto-mute:", "  enabled: true", "  words:", "    - word: \"am\"", "      duration: \"3h\"", "      reason: \"Benim \\\"sebebim\\\"\"",
                "    - word: \"kelimem\"", "      duration: \"2d\"", "      reason: \"Yasak\"", "    - word: \"bozuk\"", "      duration: \"yanlis\""), StandardCharsets.UTF_8);
        List<String> mine = ChatRules.carry(old, Logger.getAnonymousLogger());
        assertEquals(3, mine.size());
        ChatRules r = of(ChatRules.replaceWords(file(), mine));
        assertEquals("Benim \"sebebim\"", r.filter.swear("am").reason);
        assertEquals(3 * 3_600_000L, r.filter.swear("am").ms);
        assertEquals(2 * 86_400_000L, r.filter.swear("kelimem").ms);
        assertEquals("Küfür", r.filter.swear("bozuk").reason);
        assertNotNull(r.filter.swear("orospu"));
        assertEquals(20, r.filter.words().size());
        assertTrue(ChatRules.carry(new File(folder.getRoot(), "yok.yml"), Logger.getAnonymousLogger()).isEmpty());
    }

    @Test
    public void badValuesFallBack() {
        ChatRules r = of(Arrays.asList("komutlar: evet", "mute:", "  varsayilan-sure: abc", "kufur:", "  kelimeler:", "    - { kelime: 123, sure: xx }", "    - { sure: 1h }", "yapay-zeka:", "  aktif: true"));
        assertEquals(BanRules.Take.EVET, r.commands);
        assertEquals(3_600_000L, r.fallback);
        assertEquals(1, r.filter.words().size());
        assertEquals(3_600_000L, r.filter.swear("123").ms);
        assertNull(r.filter.swear("1234"));
        assertFalse(r.judge);
    }
}
