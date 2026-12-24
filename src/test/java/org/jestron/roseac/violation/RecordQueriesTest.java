package org.jestron.roseac.violation;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Yetkili karnesi, islemler ve ayni sebepten onceki cezalar. */
public class RecordQueriesTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();
    private Store store;

    @Before
    public void open() throws Exception {
        store = Store.sqlite(new File(folder.getRoot(), "kayitlar.db"), 0, 0);
        store.connect();
    }

    @After
    public void close() {
        store.close();
    }

    private void add(long time, String player, String by, String kind, String reason) throws Exception {
        try (PreparedStatement s = store.connect().prepareStatement("INSERT INTO roseac_ceza (zaman, uuid, oyuncu, kontrol, tur, sebep, detay) VALUES (?,?,?,?,?,?,?)")) {
            s.setLong(1, time);
            s.setString(2, "id-" + player);
            s.setString(3, player);
            s.setString(4, by);
            s.setString(5, kind);
            s.setString(6, reason);
            s.setString(7, "1 saat");
            s.executeUpdate();
        }
    }

    @Test
    public void staffCards() throws Exception {
        add(1000, "Ali", "Jestron", "yetkili-ban", "Hile");
        add(2000, "Ali", "jestron", "mute", "Küfür");
        add(3000, "Veli", "Jestron", "unmute", "x");
        add(3000, "Veli", "Rehber", "rapor", "Haklı, 2 rapor");
        add(3000, "Veli", "Fly A", "kick", "Hile");
        add(3000, "Veli", "RoseAC", "oto-mute", "Küfür");
        List<Log.Card> all = store.cards(0);
        assertEquals("kendiliginden verilen cezalar yetkili sayilmaz", 2, all.size());
        assertEquals("Jestron|1|1|1|2", all.get(0).name + "|" + all.get(0).bans + "|" + all.get(0).mutes + "|" + all.get(0).lifted + "|" + all.get(0).total());
        assertEquals(1, all.get(1).reports);
        assertEquals("tarih suzgeci", 1, store.cards(2500).get(0).total());
        assertEquals(3, store.deeds("JESTRON", 10).size());
        assertEquals("unmute|Veli|1 saat", store.deeds("jestron", 1).get(0).kind + "|" + store.deeds("jestron", 1).get(0).player + "|" + store.deeds("jestron", 1).get(0).detail);
        assertTrue(store.deeds("Fly A", 10).isEmpty());
        assertNull(all.get(0).uuid);
    }

    @Test
    public void countsSameCause() throws Exception {
        add(1000, "Ali", "Y", "mute", "Küfür");
        add(2000, "Ali", "RoseAC", "oto-mute", "Küfür");
        add(3000, "Ali", "Y", "yetkili-ban", "Hile kullanımı");
        add(3000, "Ali", "Y", "not", "Küfür");
        add(3000, "Veli", "Y", "mute", "Küfür");
        Map<String, Integer> n = store.causes("ali", null, 0);
        assertEquals(2, (int) n.get("küfür"));
        assertEquals(1, (int) n.get("hile kullanımı"));
        assertEquals("kimliginden de bulunur", 1, (int) store.causes("YeniAd", "id-Veli", 0).get("küfür"));
        assertNull(store.causes("ali", null, 2500).get("küfür"));
        assertEquals(Collections.emptyMap(), store.causes("yok", null, 0));
        // Geri alinan ceza sayilmaz; korumanin baninin affi yetkilinin banini silmez
        add(4000, "Ali", "Y", "unmute", "Yanlışlık");
        assertEquals(1, (int) store.causes("ALI", null, 0).get("küfür"));
        add(5000, "Ali", "Fly A", "gecici-ban", "Hile");
        add(6000, "Ali", "Y", "af", "x");
        assertEquals(1, (int) store.causes("ali", null, 0).get("hile kullanımı"));
        add(7000, "Ali", "Y", "yetkili-ban", "Hile kullanımı");
        add(8000, "Ali", "Y", "af", "x");
        assertEquals(1, (int) store.causes("ali", null, 0).get("hile kullanımı"));
        try (Statement s = store.connect().createStatement()) {
            assertTrue(s.executeQuery("SELECT COUNT(*) FROM roseac_mesai").next());
            // Buyuk veritabaninda butun tablo taranmasin
            for (String q : new String[]{"roseac_ihlal WHERE " + store.same("oyuncu") + " AND zaman>?", "roseac_ceza WHERE " + store.same("oyuncu"), "roseac_ceza WHERE " + store.same("kontrol")}) {
                String plan = s.executeQuery("EXPLAIN QUERY PLAN SELECT zaman, detay FROM " + q + " ORDER BY zaman DESC, id DESC LIMIT 28").getString(4);
                assertTrue(plan, plan.startsWith("SEARCH") && !plan.contains("TEMP"));
            }
        }
    }
}
