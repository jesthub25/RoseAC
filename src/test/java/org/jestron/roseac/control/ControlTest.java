package org.jestron.roseac.control;

import org.bukkit.configuration.file.YamlConfiguration;
import org.jestron.roseac.config.Punishments;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.logging.Logger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ControlTest {

    private static final long DAY = 86_400_000L;

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void codesAreRecognised() {
        assertEquals("512 345 678", Code.find("512345678"));
        assertEquals("512 345 678", Code.find("anydesk kodum: 512 345 678 kardeşim"));
        assertEquals("512 345 678", Code.find("512-345-678"));
        assertEquals("512 345 678", Code.find("kod 512.345.678."));
        assertEquals("1 634 567 891", Code.find("1634567891"));
        assertEquals("1 634 567 891", Code.find("1 634 567 891"));
        assertEquals("512 345 678", Code.find("saat 18 512345678"));
        assertEquals("ahmet_01@ad", Code.find("adresim Ahmet_01@ad."));
    }

    @Test
    public void otherNumbersAreNotCodes() {
        for (String s : new String[]{"", "tamam", "12345", "51234567", "51234567891", "05321234567", "0532 123 45 67", "5321234567", "532 123 45 67", "+90 532 123 45 67",
                "111111111", "123456789", "1234567890", "987654321", "012345678", "ben@admin.com", "a@ad.com", "2 dakika bekle 30 saniye", "192.168.1.1"}) {
            assertNull(s, Code.find(s));
        }
        assertEquals(8, Code.digits("kod 51234567"));
        assertEquals(11, Code.digits("0532 123 45 67"));
        assertEquals(0, Code.digits("2 dakika sonra"));
    }

    @Test
    public void codeIsHiddenInRecords() {
        String s = Code.mask("Ahmet: kodum 512 345 678, eskisi ahmet@ad, 15 yaşında");
        assertFalse(s, s.contains("512") || s.contains("ahmet@ad"));
        assertTrue(s, s.contains("15 yaşında") && s.startsWith("Ahmet: kodum [AnyDesk kodu]"));
    }

    @Test
    public void areasSurviveRestart() throws Exception {
        File f = new File(folder.getRoot(), "kontrol-alanlari.yml");
        Logger log = Logger.getAnonymousLogger();
        Areas a = new Areas(f, log);
        assertFalse(a.ready());
        a.put("ana", null, new Point("world", 5.5, 64, 7.5, 90, 0));
        assertFalse("yalnızca yetkili yeri yetmez", a.ready());
        a.put("ana", new Point("world", 1.5, 64, 2.5, -90, 10), null);
        a.put("ikinci", new Point("dunya.iki", -1.25, 70, 0, 0, 0), null);
        a.exit(new Point("lobi", 0, 100, 0, 0, 0));
        a.save();
        Areas b = new Areas(f, log);
        assertTrue(b.ready());
        assertEquals(2, b.all().size());
        assertEquals(5.5, b.get("ana").staffPlace().x, 0);
        assertEquals(-90, b.get("ana").player.yaw, 0);
        assertEquals("yetkili yeri yoksa oyuncununki", -1.25, b.get("ikinci").staffPlace().x, 0);
        assertEquals("dunya.iki", b.get("ikinci").player.world);
        assertEquals("lobi 0 100 0", b.exit().text());
    }

    @Test
    public void brokenAreaFileIsNotOverwritten() throws Exception {
        File f = new File(folder.getRoot(), "kontrol-alanlari.yml");
        Files.write(f.toPath(), "alanlar: [bozuk".getBytes(StandardCharsets.UTF_8));
        Areas a = new Areas(f, Logger.getAnonymousLogger());
        a.put("ana", new Point("world", 0, 0, 0, 0, 0), null);
        try {
            a.save();
            assertTrue("yazilmamaliydi", false);
        } catch (java.io.IOException expected) {
            assertEquals("alanlar: [bozuk", new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
        }
    }

    private void hubThat(String hub, String... spawn) throws Exception {
        Files.write(new File(folder.getRoot(), "hub.yml").toPath(), Collections.singletonList(hub), StandardCharsets.UTF_8);
        Files.write(new File(folder.getRoot(), "spawn.yml").toPath(), Arrays.asList(spawn), StandardCharsets.UTF_8);
    }

    private static String worlds(List<Point> p) {
        StringBuilder b = new StringBuilder();
        for (Point x : p) {
            b.append(x.world).append(':').append((int) x.x).append(' ');
        }
        return b.toString().trim();
    }

    /** HubThat'in dosya duzeni: hub tek, spawn'lar sutun sutun ve dunya basina. */
    @Test
    public void hubThatSpawnIsFound() throws Exception {
        assertTrue(Areas.hubThat(folder.getRoot(), "world", false).isEmpty());
        hubThat("hub: {world: __UNSET__, x: 0.0, y: 0.0, z: 0.0, yaw: 0.0, pitch: 0.0}", "");
        assertTrue(Areas.hubThat(folder.getRoot(), "world", false).isEmpty());
        hubThat("hub: {world: lobi, x: 1.5, y: 65.0, z: 2.5, yaw: 90.0, pitch: 0.0}",
                "spawn:", "  world: {world: world, maden: spawnlar}", "  x: {world: 10.5, maden: 20.5}", "  y: {world: 64.0, maden: 70.0}", "  z: {world: 0.5, maden: 1.5}",
                "  yaw: {world: 180.0, maden: 0.0}", "  pitch: {world: 0.0, maden: 0.0}");
        assertEquals("spawnlar:20 lobi:1 world:10 spawnlar:20", worlds(Areas.hubThat(folder.getRoot(), "maden", false)));
        assertEquals("lobi:1 world:10 spawnlar:20", worlds(Areas.hubThat(folder.getRoot(), "nether", false)));
        assertEquals("lobi:1 world:10 world:10 spawnlar:20", worlds(Areas.hubThat(folder.getRoot(), "world", true)));
        assertEquals(180, Areas.hubThat(folder.getRoot(), "world", false).get(0).yaw, 0);
        // Noktali dunya adini YAML ic ice bolum olarak okur
        hubThat("hub: {}", "spawn:", "  world:", "    dunya.iki: dunya.iki", "  x:", "    dunya.iki: 3.5", "  y:", "    dunya.iki: 3.5", "  z:", "    dunya.iki: 3.5");
        assertEquals("dunya.iki:3 dunya.iki:3", worlds(Areas.hubThat(folder.getRoot(), "dunya.iki", false)));
    }

    private static Rules rules(String... change) throws Exception {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(new InputStreamReader(ControlTest.class.getResourceAsStream("/kontrol.yml"), StandardCharsets.UTF_8));
        for (int i = 0; i < change.length; i += 2) {
            y.set(change[i], change[i + 1]);
        }
        return new Rules(y, Logger.getAnonymousLogger());
    }

    @Test
    public void shippedRules() throws Exception {
        Rules r = rules();
        assertEquals(60, r.call);
        assertEquals(120, r.code);
        assertEquals(180, r.escapeWait);
        assertEquals(300, r.staffWait);
        assertEquals("Hile kontrolüne gelmeme", r.absent.reason);
        assertEquals(30 * DAY, r.absent.time);
        assertEquals(7 * DAY, r.confessed.time);
        assertEquals(30 * DAY, r.confessedAgain.time);
        assertEquals(3, r.notifyReports);
        assertTrue(!r.announce);
        assertTrue(r.confessAuto && !r.hubFirst && r.commands.contains("login"));
        assertEquals(Arrays.asList(30 * DAY, 7 * DAY, 90 * DAY, 0L), r.bans);
        assertEquals(30 * DAY, r.keep);
    }

    /** Yazim hatasi kimseyi suresiz yasaklatmaz. */
    @Test
    public void typosDoNotBanForever() throws Exception {
        Rules r = rules("gelmeme.yasak", "30 gnü", "itiraf.yasak", "süresiz", "kod-suresi", "abc", "cagri-suresi", "45");
        assertEquals(30 * DAY, r.absent.time);
        assertEquals(0, r.confessed.time);
        assertEquals(120, r.code);
        assertEquals(45, r.call);
        assertEquals(-1, Punishments.length("yarin"));
        assertEquals(7 * DAY, Punishments.length("7"));
        assertEquals(-1, Punishments.length(""));
    }

    @Test
    public void clock() {
        assertEquals("2:00", Session.clock(120));
        assertEquals("0:05", Session.clock(5));
    }
}
