package org.jestron.roseac.violation;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class BansTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();
    private Store store;
    private BanTable t;
    private final BanBook book = new BanBook();

    @Before
    public void open() throws Exception {
        store = Store.bans(new File(folder.getRoot(), "yasaklar.db"));
        t = new BanTable(store.connect(), false);
    }

    @After
    public void close() {
        store.close();
    }

    private static String offline(String name) {
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8)).toString();
    }

    private static Ban ban(String uuid, String name, long time, long ms) {
        return new Ban(uuid, name, "", "Hile", "Yetkili", "Oyun", time, ms);
    }

    @Test
    public void savedAndReadBack() throws Exception {
        Ban a = ban(offline("Ali"), "Ali", 1000, 0), b = ban(null, "Veli", 2000, 500);
        t.save(a);
        t.save(b);
        assertTrue(a.id > 0 && b.id > a.id);
        List<Ban> now = t.active(2100);
        assertEquals(2, now.size());
        Ban r = now.get(0);
        assertEquals("Ali|Hile|Yetkili|Oyun|0", r.name + "|" + r.reason + "|" + r.by + "|" + r.source + "|" + r.until);
        assertTrue(r.known());
        assertFalse(now.get(1).known());
        // Suresi dolan yururlukte degil, ama kapatilana kadar haberi bekler
        assertEquals(1, t.active(2500).size());
        assertEquals(1, t.due(2500).size());
        assertTrue(t.expire(b, "doldu"));
        assertFalse("ikinci sunucu ayni haberi vermez", t.expire(b, "doldu"));
        assertTrue(t.due(9999).isEmpty());
        assertEquals("doldu", t.history("VELI", null).get(0).removedReason);
        assertEquals(500, t.history("veli", null).get(0).length());
    }

    @Test
    public void liftingCoversDuplicatesButNotNewer() throws Exception {
        String id = offline("Ali");
        Ban one = ban(id, "Ali", 1000, 0), two = ban(id, "Ali", 1000, 0), later = ban(id, "Ali", 5000, 0);
        t.save(one);
        t.save(two);
        t.save(later);
        Ban ip = new Ban(Ban.ADDRESS, "Ali", "85.1.2.3", "Hile", "Y", "Oyun", 900, 0);
        t.save(ip);
        one.removedBy = "Y";
        one.removedAt = 2000;
        t.save(one);
        assertEquals(2, t.active(9000).size());
        assertEquals("Y", t.get(two.id).removedBy);
        assertNull(t.get(later.id).removedBy);
        assertNull(t.get(ip.id).removedBy);
        // Adi degisse de kimliginden gecmisi bulunur
        assertEquals(4, t.history("YeniAd", id).size() + 1);
        assertEquals(4, t.all().size());
        assertFalse(t.empty());
    }

    @Test
    public void whoIsStopped() {
        long now = 10_000;
        Ban ali = ban(offline("Ali"), "Ali", 0, 0);
        book.add(ali);
        assertSame(ali, book.player(offline("Ali"), "Ali", now));
        assertSame("harf buyuklugunu degistiren", ali, book.player(offline("aLI"), "aLI", now));
        assertNull(book.player(offline("Alii"), "Alii", now));
        // Ada gore yasak: ilk giriste kimligi ogrenilir, adini degistirse de taninir
        String mojang = UUID.randomUUID().toString();
        Ban veli = ban(null, "Veli", 0, 60_000);
        book.add(veli);
        assertSame(veli, book.player(mojang, "veli", now));
        book.learn(veli, mojang);
        assertSame(veli, book.player(mojang, "BaskaAd", now));
        assertNull("adi devralan baska Mojang hesabi", book.player(UUID.randomUUID().toString(), "Veli", now));
        assertNull("suresi dolunca girer", book.player(mojang, "Veli", 60_000));
        assertEquals(1, book.expired(60_000).size());
        assertEquals(1, book.all().size());
        book.remove(ali);
        assertNull(book.player(offline("Ali"), "Ali", now));
    }

    @Test
    public void addresses() {
        Ban ip = new Ban(Ban.ADDRESS, "Ali", "85.1.2.3", "Hile", "Y", "Oyun", 0, 0);
        book.add(ip);
        assertSame(ip, book.address("85.1.2.3", 5));
        assertNull(book.address("85.1.2.4", 5));
        assertNull("IP yasagi adi yasaklamaz", book.player(offline("Ali"), "Ali", 5));
        assertEquals("Ali [85.1.*.*]", ip.shown());
        assertEquals("2a02:ff0:*", Ban.mask("2a02:ff0:12::1"));
        Ban veli = new Ban(offline("Veli"), "Veli", "90.1.1.1", "Hile", "Y", "Oyun", 0, 0);
        book.add(veli);
        assertSame(veli, book.neighbour("90.1.1.1", offline("Kardes"), "Kardes", 5));
        assertNull(book.neighbour("90.1.1.1", offline("Veli"), "Veli", 5));
        assertNull("IP yasagi yan hesap sayilmaz", book.neighbour("85.1.2.3", offline("X"), "X", 5));
        assertNull(book.neighbour("", offline("X"), "X", 5));
        for (String s : new String[]{"127.0.0.1", "10.0.0.5", "192.168.1.20", "172.17.0.2", "::1", "fd00::1", "", "ornek.com"}) {
            assertTrue(s, Bans.local(s));
        }
        assertFalse(Bans.local("85.1.2.3") || Bans.local("2a02:ff0:12::1"));
    }

    @Test
    public void replacedBanKeepsHistory() throws Exception {
        String id = offline("Ali");
        Ban old = ban(id, "Ali", 1000, 0);
        t.save(old);
        old.removedBy = "Y";
        old.removedAt = 1500;
        old.removedReason = "Yerine yenisi verildi";
        Ban next = ban(id, "Ali", 1500, 1000);
        t.save(old);
        t.save(next);
        List<Ban> all = t.history("Ali", id);
        assertEquals(2, all.size());
        assertEquals(next.id, all.get(0).id);
        assertNotEquals(null, all.get(1).removedBy);
        assertEquals(1, t.activeIds(1600).size());
    }
}
