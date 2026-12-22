package org.jestron.roseac.violation;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ReportTableTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();
    private Store store;
    private ReportTable t;

    @Before
    public void open() throws Exception {
        store = Store.sqlite(new File(folder.getRoot(), "r.db"), 0, 0);
        t = new ReportTable(store.connect());
    }

    @After
    public void close() {
        store.close();
    }

    private static String id(String name) {
        return java.util.UUID.nameUUIDFromBytes(name.getBytes()).toString();
    }

    private void report(long time, String target, String by, String reason) throws Exception {
        ReportTable.Report r = new ReportTable.Report();
        r.time = time;
        r.target = target;
        r.targetId = id(target.toLowerCase());
        r.reporter = by;
        r.reporterId = id(by);
        r.reason = reason;
        r.place = "world 1 2 3";
        r.facts = "VL 0";
        t.add(r);
    }

    private static String names(ReportTable.Page p) {
        return p.rows.stream().map(s -> s.name + s.count).collect(Collectors.joining(" "));
    }

    /** Once en cok rapor, esitse en yeni tarih. */
    @Test
    public void mostReportedFirstThenNewest() throws Exception {
        report(100, "Az", "a", "x");
        report(200, "Cok", "a", "ucuyor");
        report(300, "Cok", "b", "hizli");
        report(400, "Cok", "a", "yine");
        report(150, "Eski", "a", "x");
        report(160, "Eski", "b", "x");
        report(500, "Yeni", "a", "x");
        report(600, "Yeni", "b", "x");
        ReportTable.Page p = t.page(0, 10, false, null);
        assertEquals("Cok3 Yeni2 Eski2 Az1", names(p));
        assertEquals(4, p.total);
        assertEquals(2, p.rows.get(0).people);
        assertEquals(400, p.rows.get(0).last);
        assertEquals("yine", p.rows.get(0).reports.get(0).reason);
        assertEquals("Yeni2 Cok3 Eski2 Az1", names(t.page(0, 10, true, null)));
        assertEquals("Eski2 Az1", names(t.page(1, 2, false, null)));
        assertEquals("sayfa sonda kalir", 1, t.page(9, 2, false, null).page);
        assertEquals(2, t.page(0, 2, false, null).pages);
        ReportTable.Page online = t.page(0, 10, false, java.util.Arrays.asList(java.util.UUID.fromString(id("az")), java.util.UUID.fromString(id("yeni")), java.util.UUID.randomUUID()));
        assertEquals("yalniz cevrimiciler", "Yeni2 Az1", names(online));
        assertEquals(2, online.total);
        assertEquals("", names(t.page(0, 10, false, java.util.Collections.emptyList())));
        assertEquals(3, t.counts().get(id("cok")).count);
    }

    @Test
    public void everyReasonIsKeptUntilDeleted() throws Exception {
        for (int i = 0; i < 25; i++) {
            report(i, i < 24 ? "Supheli" : "SUPHELI", "k" + i, "sebep " + i);
        }
        report(1, "Baska", "a", "x");
        ReportTable.Suspect s = t.suspect("supheli");
        assertEquals(25, s.count);
        assertEquals(25, s.people);
        assertEquals("son adi", "SUPHELI", s.name);
        assertEquals("sebep 24", s.reports.get(0).reason);
        assertNotNull(t.suspect(s.id));
        assertEquals(2, t.counts().size());
        // Yeniden acilinca da durur
        store.close();
        open();
        assertEquals(25, t.suspect(s.id).count);
        assertEquals(25, t.delete(s.id));
        assertNull(t.suspect("supheli"));
        assertEquals("Baska1", names(t.page(0, 10, false, null)));
        assertEquals(1, t.counts().size());
    }

    @Test
    public void repeatsAndOldReports() throws Exception {
        report(1000, "A", "x", "1");
        report(3000, "A", "y", "2");
        assertEquals(1000, t.last(id("a"), id("x")));
        assertEquals(0, t.last(id("a"), id("z")));
        assertEquals(1, t.purge(2000));
        assertEquals(1, t.suspect("a").count);
        assertTrue(t.page(0, 5, false, null).rows.get(0).reports.size() == 1);
        assertEquals(0, new ReportTable(store.connect()).page(0, 5, false, null).page);
    }
}
