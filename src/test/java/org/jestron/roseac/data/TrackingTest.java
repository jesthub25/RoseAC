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
        assertNull(t.possible(0, at(0)));
        t.relative(1, 0, 0, 1);
        assertNull("ilk konum bilinmeden izlenmez", t.possible(9, at(0)));
        t.absolute(0, 64, 0, 1);
        t.moved(2, at(10), 0, 0);
        assertTrue(t.possible(2, at(11)).contains(0, 64, 0));
        t.relative(3, 0, 0, 4);
        assertFalse("onaylanmadan yeni konum sayilmaz", t.possible(3, at(11)).contains(0.5, 64, 0));
        t.moved(4, at(11), 0, 0);
        // 4 onaylandi, 5 daha degil: islenmis de olabilir (bir adim kaydi) islenmemis de
        Box maybe = t.possible(4, at(12));
        assertTrue(maybe.contains(0, 64, 0) && maybe.contains(1, 64, 0));
        assertFalse(maybe.contains(1.1, 64, 0));
        t.moved(5, at(12), 0, 0);
        Box moving = t.possible(5, at(13));
        assertTrue(moving.contains(1, 64, 0) && moving.contains(2, 64, 0));
        assertFalse(moving.contains(0.9, 64, 0) || moving.contains(2.1, 64, 0));
        t.moved(6, at(13), 0, 0);
        t.moved(7, at(14), 0, 0);
        Box done = t.possible(7, at(15));
        assertTrue(done.contains(3, 64, 0));
        assertFalse(done.contains(2.9, 64, 0));
    }

    /** Durmadan kosan hedefin eski yerleri kutudan cikar: menzil olcusu kosana karsi da siki kalir. */
    @Test
    public void runningTargetKeepsATightBox() {
        Tracked t = new Tracked();
        t.absolute(0, 64, 0, 0);
        double widest = 0;
        for (int i = 1; i < 60; i++) {
            t.relative(0.28, 0, 0, i);
            t.moved(i + 1, at(i), 5, 0);
            Box b = t.possible(i + 1, at(i + 1));
            if (i > 5) {
                widest = Math.max(widest, b.x2 - b.x1);
            }
        }
        assertTrue(String.valueOf(widest), widest < 0.6);
    }

    @Test
    public void standingAttackerStillSeesTargetArrive() {
        Tracked t = new Tracked();
        t.absolute(0, 64, 0, 1);
        t.moved(2, at(10), 0, 0);
        t.absolute(6, 64, 0, 3);
        t.moved(4, at(12), 0, 0);
        // Vuran hic hareket paketi gondermedi ama 10 tik gecti
        Box b = t.possible(14, at(22));
        assertFalse(b.contains(0, 64, 0));
        assertTrue(b.contains(6, 64, 0));
        // Istemci dondu: onay gelmedi, hedefin eski yerinde gorunmesi mumkun
        t.absolute(3, 64, 0, 14);
        Box frozen = t.possible(14, at(40));
        assertTrue(frozen.contains(6, 64, 0));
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
