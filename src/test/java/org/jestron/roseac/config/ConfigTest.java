package org.jestron.roseac.config;

import org.bukkit.configuration.file.YamlConfiguration;
import org.jestron.roseac.check.CheckType;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class ConfigTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private static YamlConfiguration resource(String name) {
        return YamlConfiguration.loadConfiguration(new InputStreamReader(ConfigTest.class.getResourceAsStream("/" + name), StandardCharsets.UTF_8));
    }

    @Test
    public void checksFileIsWrittenAndEditedInPlace() throws Exception {
        Checks c = Checks.load(folder.getRoot());
        for (CheckType t : CheckType.values()) {
            assertTrue(t.key(), c.get(t).enabled);
            assertEquals(t.key(), t.punishAt, c.get(t).punishAt, 0);
            assertEquals(t, CheckType.find(t.key()));
        }
        c.save(CheckType.FLY_A, "ceza", "ban");
        c.save(CheckType.REACH_A, "seviye", "yuksek");
        Checks again = Checks.load(folder.getRoot());
        assertEquals("ban", again.get(CheckType.FLY_A).punishment);
        assertEquals(2, again.get(CheckType.REACH_A).level);
        assertEquals("kick", again.get(CheckType.SPEED_A).punishment);
        List<String> lines = Files.readAllLines(new File(folder.getRoot(), "kontroller.yml").toPath(), StandardCharsets.UTF_8);
        assertTrue(lines.contains("# " + CheckType.FLY_A.description));
    }

    @Test
    public void missingSectionIsAddedWithoutTouchingOthers() throws Exception {
        File f = new File(folder.getRoot(), "kontroller.yml");
        Files.write(f.toPath(), Arrays.asList("# benim notum", "Fly-A:", "  aktif: false"), StandardCharsets.UTF_8);
        Checks c = Checks.load(folder.getRoot());
        assertFalse(c.get(CheckType.FLY_A).enabled);
        assertTrue(c.get(CheckType.SPEED_A).enabled);
        assertEquals("# benim notum", Files.readAllLines(f.toPath(), StandardCharsets.UTF_8).get(0));
    }

    @Test
    public void editorKeepsComments() {
        List<String> out = YamlEditor.set(Arrays.asList("A:", "  x: 1 # not", "B:", "  x: 2"), "B", "x", "3");
        assertEquals(Arrays.asList("A:", "  x: 1 # not", "B:", "  x: 3"), out);
        out = YamlEditor.set(out, "A", "x", "9");
        assertEquals("  x: 9 # not", out.get(1));
        out = YamlEditor.set(out, "A", "yeni", "5");
        assertTrue(out.contains("  yeni: 5"));
    }

    @Test
    public void durations() {
        assertEquals(7 * 86_400_000L, Punishments.duration("7d"));
        assertEquals(5_400_000L, Punishments.duration("1h30m"));
        assertEquals(0, Punishments.duration("0"));
        assertEquals(0, Punishments.duration("abc"));
    }

    @Test
    public void everyUsedMessageExists() throws Exception {
        YamlConfiguration m = resource("messages.yml");
        Set<String> used = new HashSet<>();
        java.util.regex.Pattern p = java.util.regex.Pattern.compile("\"((?:bildirim|kick|ban|komut|dondurma|menu)\\.[a-z-]+)\"");
        try (java.util.stream.Stream<java.nio.file.Path> s = Files.walk(new File("src/main/java").toPath())) {
            for (java.nio.file.Path f : (Iterable<java.nio.file.Path>) s.filter(x -> x.toString().endsWith(".java"))::iterator) {
                if (f.endsWith("Settings.java")) {
                    continue;
                }
                java.util.regex.Matcher x = p.matcher(new String(Files.readAllBytes(f), StandardCharsets.UTF_8));
                while (x.find()) {
                    used.add(x.group(1));
                }
            }
        }
        assertTrue(used.size() > 40);
        for (String k : used) {
            assertNotNull("messages.yml icinde yok: " + k, m.get(k));
        }
        YamlConfiguration c = resource("cezalar.yml");
        for (CheckType t : CheckType.values()) {
            assertTrue(t.punishment.equals("yok") || c.isConfigurationSection("cezalar." + t.punishment));
        }
        assertNotNull(resource("config.yml").getString("kayit.veritabani"));
    }

    @Test
    public void colors() {
        assertEquals("\u00a7x\u00a7f\u00a7f\u00a75\u00a7c\u00a78\u00a7aA\u00a7lB", Messages.color("&#ff5c8aA&lB"));
    }
}
