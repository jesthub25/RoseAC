package org.jestron.roseac.data;

import org.jestron.roseac.world.Box;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class TrackingTest {

    @Test
    public void laggedKeepsOldValueUntilAcknowledged() {
        Lagged l = new Lagged(0.1);
        l.set(0.1, 5);
        l.set(0.2, 10);
        assertEquals(0.2, l.now(), 0);
        assertEquals(0.1, l.min(), 0);
        l.prune(13);
        assertEquals(0.1, l.min(), 0);
        l.prune(14);
        assertEquals(0.2, l.min(), 0);
        assertTrue(l.steady());
    }

    /** tik basina 50 ms */
    private static long at(int tick) {
        return tick * 50_000_000L;
    }

    @Test
    public void trackedCoversInterpolation() {
        Tracked t = new Tracked();
        assertNull(t.possible(0, 0, at(0)));
        t.relative(1, 0, 0, 1);
        assertNull("ilk konum bilinmeden izlenmez", t.possible(9, 0, at(0)));
        t.absolute(0, 64, 0, 1);
        t.advance(2, 10, at(10));
        assertTrue(t.possible(2, 11, at(11)).contains(0, 64, 0));
        t.relative(3, 0, 0, 4);
        Box before = t.possible(3, 13, at(13));
        assertFalse("onaylanmadan yeni konum sayilmaz", before.contains(3, 64, 0));
        Box maybe = t.possible(4, 13, at(13));
        assertTrue("uygulanmis olabilir", maybe.contains(3, 64, 0) && maybe.contains(0, 64, 0));
        t.advance(5, 14, at(14));
        Box moving = t.possible(5, 14, at(14));
        assertTrue(moving.contains(0, 64, 0));
        assertTrue(moving.contains(1, 64, 0));
        assertFalse(moving.contains(3, 64, 0));
        Box done = t.possible(10, 19, at(19));
        assertTrue(done.contains(3, 64, 0));
        assertFalse(done.contains(1, 64, 0));
    }

    @Test
    public void standingAttackerStillSeesTargetArrive() {
        Tracked t = new Tracked();
        t.absolute(0, 64, 0, 1);
        t.advance(2, 5, at(10));
        t.absolute(6, 64, 0, 3);
        t.advance(4, 5, at(12));
        // Vuran hic hareket paketi gondermedi ama 10 tik gecti
        Box b = t.possible(14, 5, at(22));
        assertFalse(b.contains(0, 64, 0));
        assertTrue(b.contains(6, 64, 0));
        // Istemci dondu: onay gelmedi, hedefin eski yerde gorunmesi mumkun
        Box frozen = t.possible(4, 5, at(22));
        assertTrue(frozen.contains(0, 64, 0));
    }

    /** Oyuncu olmayan hedefte pay: sabit olanda az, kosan ya da gecikmeli olanda cok; hile menzili (6) dusuk pingde yine yakalanir. */
    @Test
    public void slackForOtherTargets() {
        assertEquals(0.25, Combat.slack(true, 0, 300), 0);
        double still = 3 + Combat.slack(false, 0, 40);
        assertTrue(String.valueOf(still), still < 5.2);
        assertTrue(Combat.slack(false, 0.5, 100) > 3);
        assertTrue(Combat.slack(false, 0, 400) > Combat.slack(false, 0, 100));
        assertTrue(Combat.slack(false, 50, -1) < 10);
    }
}
