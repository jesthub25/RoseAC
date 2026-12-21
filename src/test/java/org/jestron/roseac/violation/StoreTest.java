package org.jestron.roseac.violation;

import org.junit.Assume;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Collections;
import java.util.Locale;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Kayitlarin omru: tam zamaninda silinme ve dosyanin gercekten kuculmesi (gercek SQLite). */
public class StoreTest {

    private static final long DAY = 86_400_000L;

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();
    private File file;

    @Before
    public void driver() {
        try {
            Class.forName("org.sqlite.JDBC");
        } catch (ClassNotFoundException e) {
            Assume.assumeNoException(e);
        }
        file = new File(folder.getRoot(), "kayitlar.db");
    }

    private static long time(String s) throws Exception {
        return new SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.ROOT).parse(s).getTime();
    }

    private static void add(Connection c, long time, String player) throws Exception {
        try (PreparedStatement s = c.prepareStatement("INSERT INTO roseac_ihlal (zaman, uuid, oyuncu, kontrol, vl, detay) VALUES (?,?,?,?,?,?)")) {
            s.setLong(1, time);
            s.setString(2, "00000000-0000-0000-0000-000000000000");
            s.setString(3, player);
            s.setString(4, "Fly A");
            s.setDouble(5, 5);
            s.setString(6, "sapma=0.235 (yatay 0.000, dikey 0.235) hiz=0.176 dy=0.157 beklenen-dy=-0.078");
            s.executeUpdate();
        }
    }

    /** 3d: 12.10.2026 18:30 -> 15.10.2026 18:30. Bir saniye once durur, tam aninda gider; digerleri kalir. */
    @Test
    public void violationLeavesExactlyWhenItsTimeIsUp() throws Exception {
        Store s = Store.sqlite(file, 3 * DAY, 0);
        long at = time("12.10.2026 18:30:00");
        add(s.connect(), at, "Ahmet");
        add(s.connect(), at + 60_000, "Ahmet");
        assertEquals(time("15.10.2026 18:30:00"), s.nextExpiry());
        assertEquals(0, s.purge(time("15.10.2026 18:29:59")));
        assertEquals(1, s.purge(time("15.10.2026 18:30:00")));
        assertEquals(1, s.stats().violations);
        assertEquals(time("15.10.2026 18:31:00"), s.nextExpiry());
        assertEquals(1, s.purge(time("15.10.2026 18:31:00")));
        assertEquals(Long.MAX_VALUE, s.nextExpiry());
        s.close();
    }

    @Test
    public void spaceIsGivenBack() throws Exception {
        Store s = Store.sqlite(file, DAY, 0);
        Connection c = s.connect();
        c.setAutoCommit(false);
        for (int i = 0; i < 20_000; i++) {
            add(c, 1_000_000L + i, "SilinecekOyuncu");
        }
        c.commit();
        c.setAutoCommit(true);
        long full = s.stats().size;
        assertEquals(20_000, s.purge(1_000_000L + 20_000 + DAY));
        long empty = s.stats().size;
        assertTrue(full + " -> " + empty, full > 3_000_000 && empty < 120_000);
        s.close();
        assertFalse("silinen veri dosyada kaldi", new String(Files.readAllBytes(file.toPath()), StandardCharsets.ISO_8859_1).contains("SilinecekOyuncu"));
    }

    /** 1.1.0 dosyasi: kuculmeyen kipte, zaman dizini yok. Acilinca donusur, kayitlar durur. */
    @Test
    public void oldDatabaseIsConverted() throws Exception {
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + file.getAbsolutePath()); Statement s = c.createStatement()) {
            s.execute("PRAGMA journal_mode=WAL");
            s.execute("CREATE TABLE roseac_ihlal (id INTEGER PRIMARY KEY AUTOINCREMENT, zaman BIGINT, uuid VARCHAR(36), oyuncu VARCHAR(32), kontrol VARCHAR(32), "
                    + "vl DOUBLE, detay VARCHAR(255), ping INT, tps DOUBLE, dunya VARCHAR(64), x INT, y INT, z INT)");
            c.setAutoCommit(false);
            for (int i = 0; i < 5000; i++) {
                add(c, 1_000_000L + i, "Eski");
            }
            add(c, 5 * DAY, "Yeni");
            c.commit();
        }
        Store s = Store.sqlite(file, DAY, 0);
        try (Statement q = s.connect().createStatement(); ResultSet r = q.executeQuery("PRAGMA auto_vacuum")) {
            assertTrue(r.next());
            assertEquals(2, r.getInt(1));
        }
        assertEquals(5001, s.stats().violations);
        long before = s.stats().size;
        assertEquals(5000, s.purge(5 * DAY + 1000));
        assertEquals(1, s.stats().violations);
        assertTrue(before + " -> " + s.stats().size, s.stats().size < before / 5);
        s.close();
    }

    @Test
    public void punishmentsHaveTheirOwnTime() throws Exception {
        Store s = Store.sqlite(file, DAY, 0);
        add(s.connect(), 1000, "a");
        try (Statement q = s.connect().createStatement()) {
            q.execute("INSERT INTO roseac_ceza (zaman, uuid, oyuncu) VALUES (1000, 'u', 'a')");
        }
        assertEquals(1, s.purge(100 * DAY));
        assertEquals(1, s.stats().punishments);
        s.close();
        s = Store.sqlite(file, 0, 2 * DAY);
        add(s.connect(), 1000, "a");
        assertEquals(1, s.purge(100 * DAY));
        assertEquals(0, s.stats().punishments);
        assertEquals(1, s.stats().violations);
        assertEquals(Long.MIN_VALUE, s.cutoff(0));
        s.close();
    }

    @Test
    public void dailyFilesLoseOnlyExpiredLines() throws Exception {
        File d = folder.newFolder("kayitlar");
        File old = new File(d, "2026-10-11.log"), edge = new File(d, "2026-10-12.log"), fresh = new File(d, "2026-10-13.log"), other = new File(d, "notlar.txt");
        for (File f : new File[]{old, fresh, other}) {
            Files.write(f.toPath(), Collections.singletonList("[10:00:00] x"), StandardCharsets.UTF_8);
        }
        Files.write(edge.toPath(), Arrays.asList("[18:29:10] eski", "[18:30:00] tam", "benim notum", "[18:45:00] yeni"), StandardCharsets.UTF_8);
        Store.pruneFiles(d, time("12.10.2026 18:31:00"));
        assertFalse(old.exists());
        assertTrue(fresh.exists() && other.exists());
        assertEquals(Arrays.asList("benim notum", "[18:45:00] yeni"), Files.readAllLines(edge.toPath(), StandardCharsets.UTF_8));
        Store.pruneFiles(d, time("13.10.2026 12:00:00"));
        assertFalse(edge.exists() || fresh.exists());
        assertTrue(other.exists());
    }
}
