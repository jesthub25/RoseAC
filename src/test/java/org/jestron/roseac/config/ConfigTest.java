package org.jestron.roseac.config;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.Material;
import org.jestron.roseac.check.Category;
import org.jestron.roseac.check.CheckType;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ConfigTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private static YamlConfiguration resource(String name) {
        return YamlConfiguration.loadConfiguration(new InputStreamReader(ConfigTest.class.getResourceAsStream("/" + name), StandardCharsets.UTF_8));
    }

    private static InputStream jar(String name) {
        return ConfigTest.class.getResourceAsStream("/" + name);
    }

    private Checks load(String level) throws Exception {
        return Checks.load(folder.getRoot(), ConfigTest::jar, level);
    }

    @Test
    public void checksFileIsWrittenAndEditedInPlace() throws Exception {
        Checks c = load("orta");
        for (CheckType t : CheckType.ALL) {
            assertTrue(t.key(), c.get(t).enabled);
            assertEquals(t.key(), t.punishAt, c.get(t).punishAt, 0);
            assertEquals(t, CheckType.find(t.key()));
        }
        c.save(CheckType.FLY_A, "ceza", "ban");
        c.save(CheckType.REACH_A, "seviye", "yuksek");
        Checks again = load("orta");
        assertEquals("ban", again.get(CheckType.FLY_A).punishment);
        assertEquals(2, again.get(CheckType.REACH_A).level);
        assertEquals("kick", again.get(CheckType.SPEED_A).punishment);
        List<String> lines = Files.readAllLines(new File(folder.getRoot(), "duzeyler/orta.yml").toPath(), StandardCharsets.UTF_8);
        assertTrue(lines.contains("# " + CheckType.FLY_A.description));
    }

    @Test
    public void missingSectionIsAddedWithoutTouchingOthers() throws Exception {
        File f = new File(folder.getRoot(), "duzeyler/orta.yml");
        assertTrue(f.getParentFile().mkdirs());
        Files.write(f.toPath(), Arrays.asList("# benim notum", "Fly-A:", "  aktif: false"), StandardCharsets.UTF_8);
        Checks c = load("orta");
        assertFalse(c.get(CheckType.FLY_A).enabled);
        assertTrue(c.get(CheckType.SPEED_A).enabled);
        assertEquals("# benim notum", Files.readAllLines(f.toPath(), StandardCharsets.UTF_8).get(0));
    }

    /** Uc hazir duzey: hepsi eksiksiz, gecerli ve basit > orta > zor sirasinda gittikce siki. */
    @Test
    public void presetsGetStricter() throws Exception {
        YamlConfiguration punishments = resource("cezalar.yml");
        for (String n : Checks.BUILTIN) {
            YamlConfiguration y = resource("duzeyler/" + n + ".yml");
            for (CheckType t : CheckType.ALL) {
                for (String k : new String[]{"aktif", "engelle", "seviye", "ceza", "ceza-vl", "bildirim-vl", "dakikada-azalma"}) {
                    assertTrue(n + " " + t.key() + "." + k, y.isSet(t.key() + "." + k));
                }
                String p = y.getString(t.key() + ".ceza");
                assertTrue(n + " " + t.key() + " " + p, p.equals("yok") || punishments.isConfigurationSection("cezalar." + p));
                assertTrue(y.getDouble(t.key() + ".bildirim-vl") <= y.getDouble(t.key() + ".ceza-vl") || p.equals("yok"));
            }
        }
        Map<String, Checks> all = Checks.loadAll(folder.getRoot(), ConfigTest::jar);
        assertEquals(Checks.BUILTIN, new ArrayList<>(all.keySet()));
        Checks easy = all.get("basit"), mid = all.get("orta"), hard = all.get("zor");
        for (CheckType t : CheckType.ALL) {
            assertTrue(t.key(), easy.get(t).punishAt >= mid.get(t).punishAt && mid.get(t).punishAt >= hard.get(t).punishAt);
            assertTrue(t.key(), easy.get(t).level <= mid.get(t).level && mid.get(t).level <= hard.get(t).level);
            assertTrue(t.key(), easy.get(t).alertAt >= mid.get(t).alertAt && mid.get(t).alertAt >= hard.get(t).alertAt);
            assertTrue(t.key(), easy.get(t).decay >= mid.get(t).decay && mid.get(t).decay >= hard.get(t).decay);
        }
        assertTrue(easy.maxCps > mid.maxCps && mid.maxCps > hard.maxCps);
        assertEquals(65, mid.active());
    }

    @Test
    public void customLevelIsFoundAndCompleted() throws Exception {
        File f = new File(folder.getRoot(), "duzeyler/benim.yml");
        assertTrue(f.getParentFile().mkdirs());
        Files.write(f.toPath(), Arrays.asList("genel:", "  en-yuksek-cps: 15", "Reach-A:", "  ceza: ban"), StandardCharsets.UTF_8);
        Checks c = Checks.loadAll(folder.getRoot(), ConfigTest::jar).get("benim");
        assertEquals(15, c.maxCps);
        assertEquals("ban", c.get(CheckType.REACH_A).punishment);
        assertEquals(CheckType.REACH_A.punishAt, c.get(CheckType.REACH_A).punishAt, 0);
        assertTrue(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).contains("Fly-A:"));
        assertEquals("", Checks.name("../config"));
    }

    @Test
    public void factoryResetKeepsBackup() throws Exception {
        load("zor").save(CheckType.FLY_A, "ceza-vl", "99");
        assertEquals(99, load("zor").get(CheckType.FLY_A).punishAt, 0);
        Checks.reset(folder.getRoot(), ConfigTest::jar, "zor");
        assertTrue(load("zor").get(CheckType.FLY_A).punishAt < 99);
        assertTrue(new File(folder.getRoot(), "duzeyler/zor.yml.yedek").exists());
        assertEquals(3, Checks.loadAll(folder.getRoot(), ConfigTest::jar).size());
    }

    @Test
    public void oldSettingsAreCarriedOver() throws Exception {
        File old = new File(folder.getRoot(), "kontroller.yml");
        assertNull(Checks.migrate(folder.getRoot(), new YamlConfiguration()));
        Files.write(old.toPath(), Arrays.asList("Fly-A:", "  aktif: true", "  ceza-vl: 25"), StandardCharsets.UTF_8);
        assertNull(Checks.migrate(folder.getRoot(), new YamlConfiguration()));
        assertFalse(old.exists());
        Files.write(old.toPath(), Arrays.asList("Fly-A:", "  aktif: true", "  ceza-vl: 33"), StandardCharsets.UTF_8);
        YamlConfiguration config = new YamlConfiguration();
        config.set("en-yuksek-cps", 19);
        assertEquals("ozel", Checks.migrate(folder.getRoot(), config));
        Checks c = load("ozel");
        assertEquals(33, c.get(CheckType.FLY_A).punishAt, 0);
        assertEquals(19, c.maxCps);
        assertNull(Checks.migrate(folder.getRoot(), config));
    }

    /** Yardim menusundeki her simge, hedef ve komut gercekten var. */
    @Test
    public void guideIsComplete() throws Exception {
        Guide g = Guide.of(resource("yardim.yml"));
        assertTrue(g.topics.size() >= 10);
        String command = new String(Files.readAllBytes(new File("src/main/java/org/jestron/roseac/command/RoseCommand.java").toPath()), StandardCharsets.UTF_8);
        Set<String> places = new HashSet<>(Arrays.asList("menu", "duzey", "oyuncular", "hareket", "savas", "blok", "envanter", "paket", "suphe"));
        for (Category c : Category.values()) {
            places.add("yardim-" + c.name().toLowerCase(java.util.Locale.ROOT));
        }
        for (Guide.Topic t : g.topics) {
            assertNotNull(t.icon, Material.getMaterial(t.icon));
            assertNotNull(t.color, Material.getMaterial(t.color + "_STAINED_GLASS_PANE"));
            assertTrue(t.id, t.steps.size() > 0 && t.steps.size() <= 27 && !t.about.isEmpty());
            for (Guide.Step s : t.steps) {
                assertTrue(t.id + " " + s.icon, Material.getMaterial(s.icon) != null || s.icon.equals("SPYGLASS"));
                assertFalse(t.id + " " + s.title, s.title.isEmpty() || s.text.isEmpty());
                assertTrue(s.open, s.open.isEmpty() || places.contains(s.open) || g.topic(s.open) != null);
                if (s.command.startsWith("/roseac ")) {
                    assertTrue(s.command, command.contains("case \"" + s.command.split(" ")[1] + "\""));
                } else if (!s.command.isEmpty()) {
                    String c = s.command.substring(1).split(" ")[0];
                    YamlConfiguration own = resource("plugin.yml");
                    assertTrue(s.command, own.isConfigurationSection("commands." + c)
                            || own.getConfigurationSection("commands").getKeys(false).stream().anyMatch(k -> own.getStringList("commands." + k + ".aliases").contains(c))
                            || org.jestron.roseac.command.Commands.BANS.containsKey(c) || org.jestron.roseac.command.Commands.VANISH.containsKey(c)
                            || org.jestron.roseac.command.Commands.MUTES.containsKey(c));
                }
            }
        }
    }

    /** Liste yazilmis ileti satir satir gider; "[a, b]" gibi koseli parantezle tek satir olmaz. */
    @Test
    public void multiLineMessagesStayMultiLine() throws Exception {
        Messages m = new Messages(resource("messages.yml"));
        for (String k : new String[]{"kick.mesaj", "kick.mesaj-yetkili", "ban.mesaj", "bakim.mesaj", "uyari.mesaj", "kontrol.oyuncuya", "kontrol.alan-yok"}) {
            String t = m.text(k);
            assertFalse(k + ": " + t, t.startsWith("[") || t.endsWith("]"));
            assertTrue(k + ": " + t, t.contains("\n"));
            assertFalse(k, m.plain(k).startsWith("[") || m.plain(k).contains("{onek}"));
        }
        assertEquals("yok.boyle", m.text("yok.boyle"));
        // Degistirilmemis anahtarlar jar icindekinden gelir
        YamlConfiguration own = new YamlConfiguration();
        own.setDefaults(resource("messages.yml"));
        assertEquals(m.text("kontrol.oyuncuya"), new Messages(own).text("kontrol.oyuncuya"));
    }

    /** Sahibinin duzenledigi 1.4.0 dosyasinda rapor numarasi yazisi kalmaz; geri kalanina dokunulmaz. */
    @Test
    public void oldReportMessagesAreRenewed() {
        String old = "rapor:\n  kapali: \"benim yazim\"\n  yetkili: \"{onek}&#ffd166Rapor #{no}: &f{oyuncu} &8- &7{sebep} &8({raporlayan})\"\n"
                + "  ustlenildi: \"&bRapor #{no} artik sende\"\n  kapatildi: \"{onek}&aRapor #{no} kapatıldı.\"\n";
        String now = ConfigFile.reports(old);
        assertFalse(now, now.contains("{no}"));
        assertTrue(now, now.contains("\"benim yazim\"") && now.contains("\"&bRapor artik sende\"") && now.contains("{adet} rapor kapatıldı"));
        YamlConfiguration m = resource("messages.yml");
        assertTrue(now, now.contains("yetkili: \"" + m.getString("rapor.yetkili") + "\""));
        assertEquals(now, ConfigFile.reports(now));
    }

    /** Kontrol sisteminin iletileri: kodda gecen her anahtar dosyada, dosyadaki her anahtar kodda var. */
    @Test
    public void controlMessagesMatch() throws Exception {
        YamlConfiguration m = resource("messages.yml");
        StringBuilder code = new StringBuilder();
        for (String f : new String[]{"control/Controls", "control/ControlListener", "discord/ControlDesk", "command/ControlCommand", "command/AreaCommand", "gui/ControlMenu"}) {
            code.append(new String(Files.readAllBytes(new File("src/main/java/org/jestron/roseac/" + f + ".java").toPath()), StandardCharsets.UTF_8));
        }
        String all = code.toString();
        for (String section : new String[]{"kontrol", "kontrol.alan", "kontrol.menu"}) {
            for (String k : m.getConfigurationSection(section).getKeys(false)) {
                String base = k.startsWith("sonuc-") ? k.substring(6) : k.replaceAll("^(.*)-aciklama$", "$1");
                assertTrue(section + "." + k, all.contains("\"" + k + "\"") || all.contains("\"" + base + "\"") || all.contains("\"" + section + "." + k + "\"") || m.isConfigurationSection(section + "." + k));
            }
        }
        java.util.regex.Matcher x = java.util.regex.Pattern.compile("\"([a-z]+(?:-[a-z]+)+)\"").matcher(all);
        Set<String> files = new HashSet<>(Arrays.asList("kontrol-icerde", "kontrol-kayitlari", "cikis-sil"));
        while (x.find()) {
            String k = x.group(1);
            assertTrue(k, files.contains(k) || m.isSet("kontrol." + k) || m.isSet("kontrol.alan." + k) || m.isSet("kontrol.menu." + k));
        }
        java.util.regex.Matcher y = java.util.regex.Pattern.compile("(?:text\\(|say\\([^\";\\n]*, )\"([a-z]+)\"").matcher(new String(Files.readAllBytes(
                new File("src/main/java/org/jestron/roseac/control/Controls.java").toPath()), StandardCharsets.UTF_8));
        while (y.find()) {
            assertTrue(y.group(1), m.isSet("kontrol." + y.group(1)));
        }
    }

    /** Ban ve vanish: kodda gecen her ileti dosyada, dosyadaki her ileti kodda var; ayarlar eksiksiz ve gecerli. */
    @Test
    public void banAndVanishFilesMatch() throws Exception {
        YamlConfiguration m = resource("messages.yml");
        StringBuilder code = new StringBuilder();
        try (java.util.stream.Stream<java.nio.file.Path> s = Files.walk(new File("src/main/java").toPath())) {
            for (java.nio.file.Path f : (Iterable<java.nio.file.Path>) s.filter(x -> x.toString().endsWith(".java"))::iterator) {
                code.append(new String(Files.readAllBytes(f), StandardCharsets.UTF_8));
            }
        }
        String all = code.toString();
        for (String section : new String[]{"yasak", "vanish", "yetkilisohbet", "mute", "sohbetkontrol", "cezamenu", "karne", "dosya"}) {
            for (String k : m.getConfigurationSection(section).getKeys(false)) {
                assertTrue(section + "." + k, all.contains("\"" + section + "." + k + "\"") || k.endsWith("-aciklama") && all.contains("\"" + section + "." + k.replace("-aciklama", "") + "\"") || k.startsWith("kullanim-") && all.contains("\"yasak.kullanim-\" + what"));
            }
        }
        for (String what : new HashSet<>(org.jestron.roseac.command.Commands.BANS.values())) {
            assertTrue(what, what.equals("banlar") || m.isSet("yasak.kullanim-" + what));
        }
        java.util.logging.Logger log = java.util.logging.Logger.getAnonymousLogger();
        List<String> warnings = new ArrayList<>();
        log.setUseParentHandlers(false);
        log.addHandler(new java.util.logging.Handler() {
            @Override
            public void publish(java.util.logging.LogRecord r) {
                warnings.add(r.getMessage());
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        });
        BanRules b = new BanRules(resource("yasak.yml"), log);
        assertEquals(BanRules.Take.OTO, b.commands);
        assertEquals(BanRules.Neighbours.UYAR, b.neighbours);
        assertEquals(0, b.fallback);
        assertEquals(new ArrayList<String>(), warnings);
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString("komutlar: evet\nyan-hesap: ENGELLE\nvarsayilan-sure: 30d");
        b = new BanRules(y, log);
        assertEquals(BanRules.Take.EVET, b.commands);
        assertEquals(BanRules.Neighbours.ENGELLE, b.neighbours);
        assertEquals(30 * 86_400_000L, b.fallback);
        y.set("yan-hesap", "sil");
        new BanRules(y, log);
        assertEquals(1, warnings.size());
        List<String> shipped = new java.io.BufferedReader(new InputStreamReader(jar("config.yml"), StandardCharsets.UTF_8)).lines().collect(java.util.stream.Collectors.toList());
        List<String> ban = YamlEditor.section(shipped, "ban");
        assertTrue(ban.get(0), ban.get(0).startsWith("  # Banlar ve aflar") && ban.contains("    webhook: \"\""));
    }

    /** Degistirilmis eski vanish.yml yeni ayarlari alir, sahibinin yazdiklari durur; ikinci kez eklenmez. */
    @Test
    public void vanishFileGetsNewSettings() throws Exception {
        String old = "ucus: false\noyuncuya-vur: true", next = ConfigFile.hands(old);
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(next);
        assertTrue(next.startsWith(old) && !y.getBoolean("ucus") && y.getBoolean("oyuncuya-vur"));
        YamlConfiguration shipped = resource("vanish.yml");
        for (String k : new String[]{"blok", "etkilesim", "firlat", "canliya-vur"}) {
            assertTrue(k, y.isBoolean(k) && !y.getBoolean(k) && shipped.isBoolean(k) && !shipped.getBoolean(k));
        }
        assertEquals(next, ConfigFile.hands(next));
    }

    /** Eski config.yml'ye yetkili sohbeti aciklamasiyla girer. */
    @Test
    public void staffChatIsAddedToOldConfig() throws Exception {
        List<String> shipped = new java.io.BufferedReader(new InputStreamReader(jar("config.yml"), StandardCharsets.UTF_8)).lines().collect(java.util.stream.Collectors.toList());
        List<String> top = YamlEditor.top(shipped, "yetkili-sohbet"), room = YamlEditor.section(shipped, "yetkili-sohbet");
        assertTrue(top.get(0), top.get(0).startsWith("# Yetkili sohbeti") && top.contains("  isaret: \"#\""));
        assertTrue(room.get(0), room.get(0).startsWith("  # Oyundaki yetkili sohbeti") && room.contains("    kanal: \"\""));
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(String.join("\n", YamlEditor.append(YamlEditor.addSection(Arrays.asList("discord:", "  aktif: true", "x: 1"), "discord", room), top)));
        assertTrue(y.getBoolean("yetkili-sohbet.aktif") && y.getBoolean("discord.yetkili-sohbet.discorddan-oyuna") && y.getBoolean("discord.aktif") && y.getInt("x") == 1);
        assertEquals("#", y.getString("yetkili-sohbet.isaret"));
        for (String s : Settings.TOPS) {
            List<String> block = YamlEditor.top(shipped, s);
            assertTrue(s, block.size() > 2 && block.get(0).startsWith("# "));
        }
        y.loadFromString(String.join("\n", YamlEditor.append(Arrays.asList("x: 1"), YamlEditor.top(shipped, "sol-el"))));
        assertTrue(y.getBoolean("sol-el.fisek-yasak") && y.getInt("x") == 1);
    }

    @Test
    public void editorKeepsComments() {
        List<String> top = YamlEditor.setTop(Arrays.asList("# a", "koruma-duzeyi: orta # not", "x: 1"), "koruma-duzeyi", "zor");
        assertEquals("koruma-duzeyi: zor # not", top.get(1));
        assertTrue(YamlEditor.setTop(Arrays.asList("x: 1"), "koruma-duzeyi", "zor").contains("koruma-duzeyi: zor"));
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
        assertEquals(3 * 86_400_000L, Punishments.duration("3 gün"));
        assertEquals(3 * 86_400_000L, Punishments.duration("3 Gun"));
        assertEquals(12 * 3_600_000L, Punishments.duration("12 saat"));
        assertEquals(1_800_000L, Punishments.duration("30 dakika"));
        assertEquals("1 gün 12 saat", Punishments.format(36 * 3_600_000L));
        assertEquals("3 gün", Punishments.format(3 * 86_400_000L));
        assertEquals(0, Punishments.duration("0"));
        assertEquals(0, Punishments.duration("abc"));
    }

    @Test
    public void everyUsedMessageExists() throws Exception {
        YamlConfiguration m = resource("messages.yml");
        Set<String> used = new HashSet<>();
        java.util.regex.Pattern p = java.util.regex.Pattern.compile("\"((?:bildirim|kick|ban|komut|dondurma|menu|duzey|yardim|discord|sohbet|rapor|uyari|sicil|duyuru|bakim|kapatma|beyazliste|izleme|rapormenu|kontrol|yasak|vanish|vanishmenu|yetkilisohbet|mute|sohbetkontrol|cezamenu|karne|dosya)\\.[a-z-]*[a-z])\"");
        try (java.util.stream.Stream<java.nio.file.Path> s = Files.walk(new File("src/main/java").toPath())) {
            for (java.nio.file.Path f : (Iterable<java.nio.file.Path>) s.filter(x -> x.toString().endsWith(".java"))::iterator) {
                if (f.endsWith("Settings.java") || f.endsWith("Checks.java") || f.endsWith("Guide.java") || f.endsWith("ConfigFile.java") || f.endsWith("Punishments.java") || f.endsWith("BanRules.java") || f.endsWith("VanishRules.java") || f.endsWith("ChatRules.java")) {
                    continue;
                }
                java.util.regex.Matcher x = p.matcher(new String(Files.readAllBytes(f), StandardCharsets.UTF_8));
                while (x.find()) {
                    if (!x.group(1).endsWith(".yml")) {
                        used.add(x.group(1));
                    }
                }
            }
        }
        assertTrue(used.size() > 40);
        for (String k : used) {
            assertNotNull("messages.yml icinde yok: " + k, m.get(k));
        }
        YamlConfiguration c = resource("cezalar.yml");
        for (CheckType t : CheckType.ALL) {
            assertTrue(t.punishment.equals("yok") || c.isConfigurationSection("cezalar." + t.punishment));
        }
        assertNotNull(resource("config.yml").getString("kayit.veritabani"));
    }

    @Test
    public void retentionSetting() {
        java.util.logging.Logger log = java.util.logging.Logger.getAnonymousLogger();
        log.setUseParentHandlers(false);
        YamlConfiguration y = new YamlConfiguration();
        for (Object[] x : new Object[][]{{"3d", 3 * 86_400_000L}, {3, 3 * 86_400_000L}, {"12h", 43_200_000L}, {0, 0L}, {"suresiz", 0L}, {"abc", 777L}, {"", 777L}}) {
            y.set("a", x[0]);
            assertEquals(String.valueOf(x[0]), x[1], Settings.keep(y, "a", 777, log));
        }
        List<String> out = YamlEditor.renameRetention(Arrays.asList("kayit:", "  # Bu günden eski kayıtlar silinir (0 = hiç silinmez)", "  saklama-gun: 14", "  mysql:"), "14d");
        assertTrue(out.contains("  ihlal-suresi: 14d"));
        assertFalse(String.join("\n", out).contains("saklama-gun"));
        assertEquals("  mysql:", out.get(out.size() - 1));
        List<String> shipped = new java.io.BufferedReader(new InputStreamReader(jar("config.yml"), StandardCharsets.UTF_8)).lines().collect(java.util.stream.Collectors.toList());
        assertTrue(shipped.containsAll(YamlEditor.RETENTION) && shipped.containsAll(YamlEditor.PUNISHED));
    }

    /** Sahibinin degistirdigi 1.2.0 messages.yml: RoseAC yazilari gullenir, kendi metinleri aynen kalir. */
    @Test
    public void oldMessagesGetTheRose() throws Exception {
        String old = "onek: \"&#ff5c8a&lRoseAC &8»&7 \"\nkick:\n  mesaj:\n    - \"&#ff5c8a&lRoseAC\"\n    - \"&7benim metnim RoseAC\"\n"
                + "menu:\n  ana: \"RoseAC\"\n  oyuncular: \"RoseAC - Oyuncular\"\n";
        String now = ConfigFile.rose(old);
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(now);
        YamlConfiguration jar = resource("messages.yml");
        for (String k : new String[]{"gul", "logo", "baslik", "onek"}) {
            assertEquals(k, jar.getString(k), y.getString(k));
        }
        assertEquals(Arrays.asList("{logo}", "&7benim metnim RoseAC"), y.getStringList("kick.mesaj"));
        assertEquals(jar.getString("menu.oyuncular"), y.getString("menu.oyuncular"));
        assertEquals("{baslik}", y.getString("menu.ana"));
        assertEquals(now, ConfigFile.rose(now));
        assertFalse(jar.saveToString().contains("&#ff5c8a&lRoseAC"));
    }

    /** 1.2.0 config.yml'ye bot bolumu aciklamalariyla girer, geri kalani degismez. */
    @Test
    public void botSectionIsAddedToOldConfig() throws Exception {
        List<String> shipped = new java.io.BufferedReader(new InputStreamReader(jar("config.yml"), StandardCharsets.UTF_8)).lines().collect(java.util.stream.Collectors.toList());
        List<String> bot = YamlEditor.section(shipped, "bot");
        assertTrue(bot.get(0).startsWith("  # Discord botu") && bot.contains("  bot:") && bot.contains("    token: \"\""));
        List<String> old = Arrays.asList("discord:", "  aktif: true", "  webhook: \"x\"", "", "istemci:", "  yasakli-markalar: []");
        List<String> now = YamlEditor.addSection(old, "discord", bot);
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(String.join("\n", now));
        assertEquals("x", y.getString("discord.webhook"));
        assertFalse(y.getBoolean("discord.bot.aktif"));
        assertEquals("21:00", y.getString("discord.bot.gunluk-ozet"));
        assertTrue(y.isSet("istemci.yasakli-markalar"));
        List<String> rest = new ArrayList<>(now);
        rest.removeAll(bot);
        rest.removeIf(String::isEmpty);
        assertEquals(old.stream().filter(l -> !l.isEmpty()).collect(java.util.stream.Collectors.toList()), rest);
    }

    /** 1.3.0 config.yml (token yazilmis): yeni bolumler gelir, yazilanlar aynen kalir. */
    @Test
    public void newDiscordSectionsAreAddedOnce() throws Exception {
        List<String> shipped = new java.io.BufferedReader(new InputStreamReader(jar("config.yml"), StandardCharsets.UTF_8)).lines().collect(java.util.stream.Collectors.toList());
        List<String> old = Arrays.asList("discord:", "  aktif: false", "  bot:", "    aktif: true", "    token: \"abc\"", "    kanal: 123456789012345678", "", "# benim notum", "istemci:", "  yasakli-markalar: [x]");
        List<String> now = old;
        for (String s : Settings.SECTIONS) {
            assertTrue(s, YamlEditor.section(shipped, s).size() > 3);
            if (!s.equals("bot")) {
                now = YamlEditor.addSection(now, "discord", YamlEditor.section(shipped, s));
            }
        }
        YamlConfiguration y = new YamlConfiguration(), full = resource("config.yml");
        y.loadFromString(String.join("\n", now));
        assertEquals("abc", y.getString("discord.bot.token"));
        assertEquals(Arrays.asList("x"), y.getStringList("istemci.yasakli-markalar"));
        assertTrue(now.contains("# benim notum"));
        for (String s : Settings.SECTIONS) {
            for (String k : full.getConfigurationSection("discord." + s).getKeys(false)) {
                assertTrue(s + "." + k, s.equals("bot") || y.isSet("discord." + s + "." + k));
            }
        }
        assertFalse(y.getBoolean("discord.konsol.aktif"));
        assertEquals(Arrays.asList("op", "deop"), y.getStringList("discord.konsol.yasakli"));
        assertTrue(y.getStringList("discord.konsol.onay").contains("whitelist off"));
    }

    @Test
    public void botSettings() throws Exception {
        java.util.logging.Logger log = java.util.logging.Logger.getAnonymousLogger();
        log.setUseParentHandlers(false);
        for (Object[] x : new Object[][]{{"21:00", 1260}, {"1260", 1260}, {"9:05", 545}, {"21", 1260}, {"0", 0}, {"00:00", 0}, {"", -1}, {"25:00", -1}, {"abc", -1}}) {
            assertEquals(String.valueOf(x[0]), x[1], Settings.clock((String) x[0], log));
        }
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString("a: [123456789012345678, '<@&223456789012345678>', yanlis]\nb: 123456789012345678\nc: ''\nd: '123456789012345678, 223456789012345678'");
        assertEquals(new HashSet<>(Arrays.asList("123456789012345678", "223456789012345678")), Settings.ids(y, "a", log));
        assertEquals(1, Settings.ids(y, "b", log).size());
        assertEquals(0, Settings.ids(y, "c", log).size());
        assertEquals(2, Settings.ids(y, "d", log).size());
        assertEquals("7d", Punishments.brief(7 * 86_400_000L));
        assertEquals("1d12h", Punishments.brief(36 * 3_600_000L));
        assertEquals("", Punishments.brief(0));
    }

    @Test
    public void colors() {
        assertEquals("\u00a7x\u00a7f\u00a7f\u00a75\u00a7c\u00a78\u00a7aA\u00a7lB", Messages.color("&#ff5c8aA&lB"));
    }
}
